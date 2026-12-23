package com.repcheck.api.service;

import com.repcheck.api.domain.FormCheck;
import com.repcheck.api.domain.OneRMCalculator;
import com.repcheck.api.domain.SetVariant;
import com.repcheck.api.dto.WorkoutDtos.CreateWorkoutRequest;
import com.repcheck.api.dto.WorkoutDtos.ExerciseBlock;
import com.repcheck.api.dto.WorkoutDtos.PageResponse;
import com.repcheck.api.dto.WorkoutDtos.PreviousPerformance;
import com.repcheck.api.dto.WorkoutDtos.SetRequest;
import com.repcheck.api.dto.WorkoutDtos.SetResponse;
import com.repcheck.api.dto.WorkoutDtos.TopSetResponse;
import com.repcheck.api.dto.WorkoutDtos.VariantPerformance;
import com.repcheck.api.dto.WorkoutDtos.WorkoutDetail;
import com.repcheck.api.dto.WorkoutDtos.WorkoutSummary;
import com.repcheck.api.entity.Exercise;
import com.repcheck.api.entity.ExerciseHistory;
import com.repcheck.api.entity.SessionSet;
import com.repcheck.api.entity.WorkoutSession;
import com.repcheck.api.exception.ApiException;
import com.repcheck.api.repository.ExerciseHistoryRepository;
import com.repcheck.api.repository.SessionExerciseCount;
import com.repcheck.api.repository.SessionSetRepository;
import com.repcheck.api.repository.WorkoutSessionRepository;
import com.repcheck.api.repository.WorkoutTemplateRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkoutService {

    private final WorkoutSessionRepository sessions;
    private final SessionSetRepository sets;
    private final ExerciseHistoryRepository histories;
    private final ExerciseCatalog exercises;
    private final WorkoutTemplateRepository templates;
    private final ExerciseService exerciseService;
    private final HistoryService historyService;
    private final AnalyticsService analyticsService;
    private final Clock clock;

    public WorkoutService(WorkoutSessionRepository sessions, SessionSetRepository sets,
                          ExerciseHistoryRepository histories, ExerciseCatalog exercises,
                          WorkoutTemplateRepository templates, ExerciseService exerciseService,
                          HistoryService historyService, AnalyticsService analyticsService, Clock clock) {
        this.sessions = sessions;
        this.sets = sets;
        this.histories = histories;
        this.exercises = exercises;
        this.templates = templates;
        this.exerciseService = exerciseService;
        this.historyService = historyService;
        this.analyticsService = analyticsService;
        this.clock = clock;
    }

    /**
     * Saves a session, then in the same transaction refreshes everything derived
     * from it: per-exercise history (the arrows), daily load and weekly volume.
     */
    @Transactional
    public WorkoutDetail create(UUID userId, CreateWorkoutRequest request) {
        LocalDate today = LocalDate.now(clock);
        LocalDate date = request.sessionDate() != null ? request.sessionDate() : today;
        if (date.isAfter(today)) {
            throw ApiException.badRequest("sessionDate cannot be in the future");
        }
        Set<UUID> exerciseIds = new LinkedHashSet<>();
        request.sets().forEach(s -> exerciseIds.add(s.exerciseId()));
        Map<UUID, Exercise> exerciseById = exerciseService.requireVisible(userId, exerciseIds);
        if (request.templateId() != null) {
            templates.findByIdAndUserId(request.templateId(), userId)
                    .orElseThrow(() -> ApiException.notFound("Template"));
        }

        double volume = 0;
        for (SetRequest set : request.sets()) {
            if (set.cleanReps() != null && set.cleanReps() > set.reps()) {
                throw ApiException.badRequest("cleanReps cannot be more than reps");
            }
            volume += set.weightKg() * set.reps() * sides(set, exerciseById);
        }
        WorkoutSession session = new WorkoutSession();
        session.setUserId(userId);
        session.setTemplateId(request.templateId());
        session.setName(request.name() == null || request.name().isBlank() ? null : request.name().trim());
        session.setSessionDate(date);
        session.setDurationMinutes(request.durationMinutes());
        session.setNotes(request.notes());
        session.setTotalVolumeKg(OneRMCalculator.round2(volume));
        sessions.saveAndFlush(session);

        Map<UUID, Integer> setNumbers = new HashMap<>();
        List<SessionSet> rows = new ArrayList<>();
        for (SetRequest set : request.sets()) {
            SessionSet row = new SessionSet();
            row.setSessionId(session.getId());
            row.setExerciseId(set.exerciseId());
            row.setSequence(rows.size());
            row.setSetNumber(setNumbers.merge(set.exerciseId(), 1, Integer::sum));
            row.setWeightKg(set.weightKg());
            row.setReps(set.reps());
            // Stored only when form actually broke; null means the whole set was clean.
            row.setCleanReps(set.cleanReps() != null && set.cleanReps() < set.reps() ? set.cleanReps() : null);
            row.setEstimatedOneRm(OneRMCalculator.estimate(set.weightKg(),
                    FormCheck.effectiveReps(set.reps(), set.cleanReps())));
            row.setRestSeconds(set.restSeconds());
            row.setHoldSeconds(set.holdSeconds() != null && set.holdSeconds() > 0 ? set.holdSeconds() : null);
            row.setGrip(set.grip());
            row.setUnilateral(Boolean.TRUE.equals(set.unilateral()));
            row.setSides(sides(set, exerciseById));
            rows.add(row);
        }
        sets.saveAll(rows);
        sets.flush();

        Map<BlockKey, ExerciseHistory> historyByBlock = new HashMap<>();
        for (ExerciseHistory h : historyService.rebuildAll(userId, exerciseIds)) {
            if (h.getSessionId().equals(session.getId())) {
                historyByBlock.put(new BlockKey(h.getExerciseId(), h.variant()), h);
            }
        }
        analyticsService.onWorkoutChanged(userId, date);
        // Built from what is already in memory, so the reply costs no extra queries.
        return toDetail(session, rows, exerciseById, historyByBlock);
    }

    @Transactional
    public void delete(UUID userId, UUID sessionId) {
        WorkoutSession session = require(userId, sessionId);
        Set<UUID> exerciseIds = new LinkedHashSet<>();
        sets.findBySessionIdOrderBySequenceAsc(sessionId).forEach(s -> exerciseIds.add(s.getExerciseId()));
        LocalDate date = session.getSessionDate();

        sets.deleteBySessionId(sessionId);
        sessions.delete(session);
        sessions.flush();

        historyService.rebuildAll(userId, exerciseIds);
        analyticsService.onWorkoutChanged(userId, date);
    }

    @Transactional(readOnly = true)
    public WorkoutDetail detail(UUID userId, UUID sessionId) {
        WorkoutSession session = require(userId, sessionId);
        List<SessionSet> sessionSets = sets.findBySessionIdOrderBySequenceAsc(sessionId);

        Set<UUID> ids = new LinkedHashSet<>();
        sessionSets.forEach(s -> ids.add(s.getExerciseId()));
        Map<UUID, Exercise> exerciseById = loadExercises(ids);
        Map<BlockKey, ExerciseHistory> historyByBlock = new HashMap<>();
        histories.findBySessionIdIn(List.of(sessionId)).forEach(h -> historyByBlock.put(new BlockKey(h.getExerciseId(), h.variant()), h));
        return toDetail(session, sessionSets, exerciseById, historyByBlock);
    }

    /** One block on the workout page: an exercise done one way. */
    private record BlockKey(UUID exerciseId, SetVariant variant) {
    }

    private static int sides(SetRequest set, Map<UUID, Exercise> exerciseById) {
        return SetVariant.sides(Boolean.TRUE.equals(set.unilateral()), exerciseById.get(set.exerciseId()).getEquipment());
    }

    private static WorkoutDetail toDetail(WorkoutSession session, List<SessionSet> sessionSets,
                                          Map<UUID, Exercise> exerciseById,
                                          Map<BlockKey, ExerciseHistory> historyByBlock) {
        Map<BlockKey, List<SessionSet>> byBlock = new LinkedHashMap<>();
        sessionSets.forEach(s -> byBlock.computeIfAbsent(new BlockKey(s.getExerciseId(), s.variant()), k -> new ArrayList<>()).add(s));
        List<ExerciseBlock> blocks = new ArrayList<>();
        for (Map.Entry<BlockKey, List<SessionSet>> entry : byBlock.entrySet()) {
            BlockKey key = entry.getKey();
            Exercise exercise = exerciseById.get(key.exerciseId());
            ExerciseHistory history = historyByBlock.get(key);
            blocks.add(new ExerciseBlock(key.exerciseId(),
                    exercise == null ? "Unknown" : exercise.getName(),
                    exercise == null ? null : exercise.getMuscleGroup(),
                    history == null ? 0 : history.getBestOneRm(),
                    history == null ? null : history.getDeltaPct(),
                    history == null ? "NEW" : history.getDeltaDirection(),
                    history == null ? null : history.getSessionsSinceBest(),
                    history != null && history.isPr(),
                    history == null ? null : FormCheck.formPct(history.getTotalReps(), history.getCleanReps()),
                    key.variant().grip(), key.variant().unilateral(),
                    entry.getValue().stream().map(WorkoutService::toSetResponse).toList()));
        }
        return new WorkoutDetail(session.getId(), session.getName(), session.getSessionDate(),
                session.getDurationMinutes(), session.getNotes(), session.getTotalVolumeKg(),
                session.getTemplateId(), blocks);
    }

    @Transactional(readOnly = true)
    public PageResponse<WorkoutSummary> list(UUID userId, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<WorkoutSession> found = sessions.findByUserIdOrderBySessionDateDescCreatedAtDesc(
                userId, PageRequest.of(Math.max(page, 0), safeSize));
        List<UUID> ids = found.getContent().stream().map(WorkoutSession::getId).toList();

        Map<UUID, Integer> setCounts = new HashMap<>();
        Map<UUID, Set<UUID>> exerciseIds = new HashMap<>();
        Map<UUID, Map<String, Integer>> muscleSets = new HashMap<>();
        if (!ids.isEmpty()) {
            // Counted by the database: 60 workouts are about 300 rows this way, and over 1,000 sets otherwise.
            List<SessionExerciseCount> logged = sets.countBySession(ids);
            Map<UUID, Exercise> exerciseById = exercises.byId(
                    logged.stream().map(SessionExerciseCount::exerciseId).distinct().toList());
            for (SessionExerciseCount row : logged) {
                int count = Math.toIntExact(row.sets());
                setCounts.merge(row.sessionId(), count, Integer::sum);
                exerciseIds.computeIfAbsent(row.sessionId(), k -> new LinkedHashSet<>()).add(row.exerciseId());
                Exercise exercise = exerciseById.get(row.exerciseId());
                if (exercise != null) {
                    muscleSets.computeIfAbsent(row.sessionId(), k -> new TreeMap<>())
                            .merge(exercise.getMuscleGroup(), count, Integer::sum);
                }
            }
        }
        Map<UUID, int[]> arrows = new HashMap<>();
        if (!ids.isEmpty()) {
            for (ExerciseHistory history : histories.findBySessionIdIn(ids)) {
                int[] counts = arrows.computeIfAbsent(history.getSessionId(), k -> new int[3]);
                if ("UP".equals(history.getDeltaDirection())) {
                    counts[0]++;
                } else if ("DOWN".equals(history.getDeltaDirection())) {
                    counts[1]++;
                }
                if (history.isPr()) {
                    counts[2]++;
                }
            }
        }
        List<WorkoutSummary> items = found.getContent().stream().map(s -> {
            int[] counts = arrows.getOrDefault(s.getId(), new int[3]);
            return new WorkoutSummary(s.getId(), s.getName(), s.getSessionDate(), s.getDurationMinutes(),
                    s.getTotalVolumeKg(), exerciseIds.getOrDefault(s.getId(), Set.of()).size(),
                    setCounts.getOrDefault(s.getId(), 0), counts[0], counts[1], counts[2],
                    muscleSets.getOrDefault(s.getId(), Map.of()));
        }).toList();
        return new PageResponse<>(items, found.getNumber(), found.getSize(), found.getTotalElements());
    }

    /**
     * Last logged performance for each exercise, used as the "last time" hint, plus the last time for each
     * grip and side mode so today's sets are compared like for like. Two queries in total.
     */
    @Transactional(readOnly = true)
    public List<PreviousPerformance> previous(UUID userId, Collection<UUID> exerciseIds) {
        Set<UUID> wanted = new LinkedHashSet<>(exerciseIds);
        if (wanted.isEmpty()) {
            return List.of();
        }
        // Ordered oldest first, so the last row seen per exercise (and per variant) is the latest.
        Map<UUID, ExerciseHistory> latest = new HashMap<>();
        Map<UUID, Map<SetVariant, ExerciseHistory>> latestByVariant = new HashMap<>();
        Map<BlockKey, Map<Double, Integer>> repsByWeight = new HashMap<>();
        for (ExerciseHistory h : histories.findByUserIdAndExerciseIdInOrderBySessionDateAsc(userId, wanted)) {
            latest.put(h.getExerciseId(), h);
            latestByVariant.computeIfAbsent(h.getExerciseId(), k -> new LinkedHashMap<>()).put(h.variant(), h);
            if (h.getTopSetWeightKg() != null) {
                repsByWeight.computeIfAbsent(new BlockKey(h.getExerciseId(), h.variant()), k -> new LinkedHashMap<>())
                        .put(h.getTopSetWeightKg(), h.getTopSetReps());
            }
        }
        Set<UUID> sessionIds = new HashSet<>();
        latestByVariant.values().forEach(rows -> rows.values().forEach(h -> sessionIds.add(h.getSessionId())));
        Map<String, List<SessionSet>> setsBySessionAndExercise = new HashMap<>();
        if (!sessionIds.isEmpty()) {
            List<SessionSet> found = new ArrayList<>(sets.findBySessionIdIn(sessionIds));
            found.sort(Comparator.comparingInt(SessionSet::getSequence));
            for (SessionSet set : found) {
                setsBySessionAndExercise.computeIfAbsent(set.getSessionId() + "/" + set.getExerciseId(),
                        k -> new ArrayList<>()).add(set);
            }
        }
        List<PreviousPerformance> result = new ArrayList<>();
        for (UUID exerciseId : wanted) {
            ExerciseHistory last = latest.get(exerciseId);
            if (last == null) {
                continue;
            }
            List<SetResponse> lastSets = setsBySessionAndExercise
                    .getOrDefault(last.getSessionId() + "/" + exerciseId, List.of()).stream()
                    .map(WorkoutService::toSetResponse)
                    .toList();
            List<VariantPerformance> variants = new ArrayList<>();
            for (ExerciseHistory row : latestByVariant.get(exerciseId).values()) {
                variants.add(new VariantPerformance(row.getGrip(), row.isUnilateral(), row.getSessionDate(),
                        setsBySessionAndExercise.getOrDefault(row.getSessionId() + "/" + exerciseId, List.of()).stream()
                                .filter(s -> s.variant().equals(row.variant()))
                                .map(WorkoutService::toSetResponse)
                                .toList(),
                        repsByWeight.getOrDefault(new BlockKey(exerciseId, row.variant()), Map.of()).entrySet().stream()
                                .map(e -> new TopSetResponse(e.getKey(), e.getValue()))
                                .toList()));
            }
            result.add(new PreviousPerformance(exerciseId, last.getSessionDate(), last.getBestOneRm(), lastSets, variants));
        }
        return result;
    }

    private WorkoutSession require(UUID userId, UUID sessionId) {
        return sessions.findByIdAndUserId(sessionId, userId).orElseThrow(() -> ApiException.notFound("Workout"));
    }

    private Map<UUID, Exercise> loadExercises(Collection<UUID> ids) {
        return exercises.byId(ids);
    }

    private static SetResponse toSetResponse(SessionSet set) {
        return new SetResponse(set.getSetNumber(), set.getWeightKg(), set.getReps(), set.getCleanReps(),
                set.getEstimatedOneRm(), set.getRestSeconds(), set.getHoldSeconds(),
                set.getGrip(), set.isUnilateral());
    }
}
