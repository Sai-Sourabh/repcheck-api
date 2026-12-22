package com.repcheck.api.service;

import com.repcheck.api.domain.FormCheck;
import com.repcheck.api.domain.OneRMCalculator;
import com.repcheck.api.domain.ProgressJudge;
import com.repcheck.api.domain.SetVariant;
import com.repcheck.api.domain.OneRMCalculator.Delta;
import com.repcheck.api.entity.ExerciseHistory;
import com.repcheck.api.repository.ExerciseHistoryRepository;
import com.repcheck.api.repository.SessionSetRepository;
import com.repcheck.api.repository.SetWithSession;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains exercise_history: one pre-computed row per exercise and variant (grip, one side at a time)
 * per session, holding the best estimated 1RM and its change against the last session with that variant.
 */
@Service
public class HistoryService {

    /** Raise this when the progress rules change: past workouts are then recoloured on the next start. */
    public static final int RULES_VERSION = 3;

    private final SessionSetRepository sets;
    private final ExerciseHistoryRepository histories;

    public HistoryService(SessionSetRepository sets, ExerciseHistoryRepository histories) {
        this.sets = sets;
        this.histories = histories;
    }

    /**
     * Rebuilds the whole chain for one exercise. Rebuilding (instead of
     * appending) keeps every arrow correct when a session is back-dated or deleted.
     */
    @Transactional
    public void rebuild(UUID userId, UUID exerciseId) {
        rebuildAll(userId, List.of(exerciseId));
    }

    /**
     * Rebuilds the chains for several exercises with four queries in total
     * (lock, read sets, delete old rows, batch insert), however many exercises there are.
     * Returns the new rows.
     */
    @Transactional
    public List<ExerciseHistory> rebuildAll(UUID userId, Collection<UUID> exerciseIds) {
        if (exerciseIds.isEmpty()) {
            return List.of();
        }
        histories.lockUser(userId.toString());
        // exercise and variant -> session -> sets, both in date order
        Map<Chain, Map<UUID, List<SetWithSession>>> byChain = new LinkedHashMap<>();
        for (SetWithSession set : sets.findForExercises(userId, exerciseIds)) {
            Chain chain = new Chain(set.exerciseId(), new SetVariant(set.grip(), Boolean.TRUE.equals(set.unilateral())));
            byChain.computeIfAbsent(chain, k -> new LinkedHashMap<>())
                    .computeIfAbsent(set.sessionId(), k -> new ArrayList<>()).add(set);
        }
        histories.deleteForExercises(userId, exerciseIds);

        List<ExerciseHistory> rows = new ArrayList<>();
        for (Map.Entry<Chain, Map<UUID, List<SetWithSession>>> entry : byChain.entrySet()) {
            chain(userId, entry.getKey(), entry.getValue(), rows);
        }
        return histories.saveAll(rows);
    }

    /** Sets that may be compared with each other. */
    private record Chain(UUID exerciseId, SetVariant variant) {
    }

    private static void chain(UUID userId, Chain chain, Map<UUID, List<SetWithSession>> bySession,
                              List<ExerciseHistory> rows) {
        Double previousMetric = null;
        double bestEver = 0;
        ProgressJudge.TopSet previousTop = null;
        boolean previousToppedOut = false;
        Map<Long, Integer> repsAtWeight = new java.util.HashMap<>();
        for (Map.Entry<UUID, List<SetWithSession>> entry : bySession.entrySet()) {
            List<SetWithSession> sessionSets = entry.getValue();
            SetWithSession best = sessionSets.get(0);
            SetWithSession top = null;
            double volume = 0;
            double topWeight = 0;
            int totalReps = 0;
            int cleanReps = 0;
            boolean toppedOut = true;
            for (SetWithSession set : sessionSets) {
                // Volume counts every rep; progress below counts clean reps only.
                volume += set.weightKg() * set.reps() * set.sides();
                topWeight = Math.max(topWeight, set.weightKg());
                totalReps += set.reps();
                cleanReps += clean(set);
                toppedOut &= clean(set) == 0 || clean(set) >= ProgressJudge.RANGE_TOP;
                if (isBetter(set, best)) {
                    best = set;
                }
                if (clean(set) > 0 && (top == null || kg(set) > kg(top) || (kg(set) == kg(top) && clean(set) > clean(top)))) {
                    top = set;
                }
            }
            // Bodyweight sets have no load, so progress is clean reps times seconds held.
            double metric = best.estimatedOneRm() > 0 ? best.estimatedOneRm() : bodyweightScore(best);
            Delta delta = OneRMCalculator.delta(previousMetric, metric);
            // Weighted lifts: the colour comes from the top set, like for like (see ProgressJudge).
            ProgressJudge.TopSet currentTop = top != null && kg(top) > 0 ? new ProgressJudge.TopSet(kg(top), clean(top)) : null;
            if (currentTop != null && delta.direction() != OneRMCalculator.Direction.NEW) {
                delta = new Delta(delta.pct(), previousTop == null
                        ? OneRMCalculator.Direction.NEW
                        : ProgressJudge.judgeV3(previousTop, currentTop, repsAtWeight, previousToppedOut));
            }

            ExerciseHistory row = new ExerciseHistory();
            row.setUserId(userId);
            row.setExerciseId(chain.exerciseId());
            row.setGrip(chain.variant().grip());
            row.setUnilateral(chain.variant().unilateral());
            row.setSessionId(entry.getKey());
            row.setSessionDate(best.sessionDate());
            row.setBestOneRm(best.estimatedOneRm());
            row.setBestWeightKg(best.weightKg());
            row.setBestReps(clean(best));
            row.setTotalVolumeKg(OneRMCalculator.round2(volume));
            row.setTotalSets(sessionSets.size());
            row.setTotalReps(totalReps);
            row.setCleanReps(cleanReps);
            row.setTopWeightKg(topWeight);
            row.setDeltaPct(delta.pct());
            row.setDeltaDirection(delta.direction().name());
            row.setPr(previousMetric != null && metric > bestEver);
            row.setRulesVersion(RULES_VERSION);
            row.setTopSetWeightKg(currentTop == null ? null : currentTop.weightKg());
            row.setTopSetReps(currentTop == null ? null : currentTop.reps());
            rows.add(row);

            previousMetric = metric;
            bestEver = Math.max(bestEver, metric);
            if (currentTop != null) {
                repsAtWeight.put(ProgressJudge.grams(currentTop.weightKg()), currentTop.reps());
                previousTop = currentTop;
                previousToppedOut = toppedOut;
            }
        }
    }

    private static boolean isBetter(SetWithSession candidate, SetWithSession best) {
        int byOneRm = Double.compare(candidate.estimatedOneRm(), best.estimatedOneRm());
        if (byOneRm != 0) {
            return byOneRm > 0;
        }
        return bodyweightScore(candidate) > bodyweightScore(best);
    }

    /** Clean reps × seconds held (a set logged without a hold counts each rep as one second). */
    static double bodyweightScore(SetWithSession set) {
        Integer hold = set.holdSeconds();
        return (double) clean(set) * Math.max(1, hold == null ? 0 : hold);
    }

    private static double kg(SetWithSession set) {
        return set.weightKg() == null ? 0 : set.weightKg();
    }

    private static int clean(SetWithSession set) {
        return FormCheck.effectiveReps(set.reps(), set.cleanReps());
    }
}
