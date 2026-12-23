package com.repcheck.api.domain;

import com.repcheck.api.domain.OneRMCalculator.Direction;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * Decides green / yellow / red for a session's top set (heaviest weight, most clean reps at it).
 *
 * <ol>
 *   <li>Same weight as last session's top set, or as the last time this weight was the top set: count clean reps.
 *       One or more extra is progress, equal or one fewer is a hold, two or more fewer is a slip.</li>
 *   <li>Heavier with at least as many reps: progress. Lighter with fewer reps: slip.</li>
 *   <li>Either set above 12 reps: a hold (estimated 1RM is unreliable that high).</li>
 *   <li>Otherwise Epley estimated 1RM, with a band wide enough for day-to-day swing:
 *       ±2.5% when both sets are 10 reps or fewer, ±4% when either is 11 or 12.</li>
 * </ol>
 * The bands follow the reported ~4% day-to-day variation in strength and the spread between 1RM formulas at higher reps.
 */
public final class ProgressJudge {

    public static final int HIGH_REPS = 12;
    public static final int LOW_REPS = 10;
    public static final double BAND_LOW_REPS_PCT = 2.5;
    public static final double BAND_MID_REPS_PCT = 4.0;
    public static final double BAND_HIGH_REPS_PCT = 5.0;
    /** The rep range the app plans in: all sets at the top means add weight and start again from the bottom. */
    public static final int RANGE_TOP = 12;
    public static final int RANGE_BOTTOM = 6;

    private ProgressJudge() {
    }

    /** A session's top set: weight and clean reps. */
    public record TopSet(double weightKg, int reps) {
    }

    /**
     * @param previous       last session's top set, or null for the first session
     * @param current        this session's top set
     * @param repsAtWeight   clean reps of the most recent earlier top set at each weight (key: weight in grams)
     */
    public static Direction judge(TopSet previous, TopSet current, Map<Long, Integer> repsAtWeight) {
        if (previous == null) {
            return Direction.NEW;
        }
        if (sameWeight(previous.weightKg(), current.weightKg())) {
            return byReps(previous.reps(), current.reps());
        }
        Integer earlier = repsAtWeight == null ? null : repsAtWeight.get(grams(current.weightKg()));
        if (earlier != null) {
            return byReps(earlier, current.reps());
        }
        boolean heavier = current.weightKg() > previous.weightKg();
        if (heavier && current.reps() >= previous.reps()) {
            return Direction.UP;
        }
        if (!heavier && current.reps() < previous.reps()) {
            return Direction.DOWN;
        }
        if (previous.reps() > HIGH_REPS || current.reps() > HIGH_REPS) {
            return Direction.SAME;
        }
        double before = OneRMCalculator.estimate(previous.weightKg(), previous.reps());
        double now = OneRMCalculator.estimate(current.weightKg(), current.reps());
        if (before <= 0) {
            return now > 0 ? Direction.UP : Direction.SAME;
        }
        double pct = (now - before) / before * 100.0;
        double band = previous.reps() <= LOW_REPS && current.reps() <= LOW_REPS ? BAND_LOW_REPS_PCT : BAND_MID_REPS_PCT;
        if (Math.abs(pct) <= band) {
            return Direction.SAME;
        }
        return pct > 0 ? Direction.UP : Direction.DOWN;
    }

    /**
     * V2 of {@link #judge}, with two changes:
     * <ol>
     *   <li>Moving up in weight after reaching 12 on every set is never a slip while at least 6 reps are clean:
     *       it is what the app asks for. Progress when the estimated 1RM rose or the reps beat the last time at
     *       this weight, otherwise a hold.</li>
     *   <li>Above 12 reps the estimate is used after all, but only a change over 5% counts.</li>
     * </ol>
     *
     * @param previousToppedOut every set of the previous session reached 12 clean reps
     */
    public static Direction judgeV2(TopSet previous, TopSet current, Map<Long, Integer> repsAtWeight,
                                    boolean previousToppedOut) {
        if (previous == null) {
            return Direction.NEW;
        }
        if (sameWeight(previous.weightKg(), current.weightKg())) {
            return byReps(previous.reps(), current.reps());
        }
        double before = OneRMCalculator.estimate(previous.weightKg(), previous.reps());
        double now = OneRMCalculator.estimate(current.weightKg(), current.reps());
        Integer earlier = repsAtWeight == null ? null : repsAtWeight.get(grams(current.weightKg()));
        boolean heavier = current.weightKg() > previous.weightKg();
        if (previousToppedOut && heavier && current.reps() >= RANGE_BOTTOM) {
            return now > before || (earlier != null && current.reps() > earlier) ? Direction.UP : Direction.SAME;
        }
        if (earlier != null) {
            return byReps(earlier, current.reps());
        }
        if (heavier && current.reps() >= previous.reps()) {
            return Direction.UP;
        }
        if (!heavier && current.reps() < previous.reps()) {
            return Direction.DOWN;
        }
        if (before <= 0) {
            return now > 0 ? Direction.UP : Direction.SAME;
        }
        int mostReps = Math.max(previous.reps(), current.reps());
        double band = mostReps > HIGH_REPS ? BAND_HIGH_REPS_PCT
                : mostReps > LOW_REPS ? BAND_MID_REPS_PCT : BAND_LOW_REPS_PCT;
        double pct = (now - before) / before * 100.0;
        if (Math.abs(pct) <= band) {
            return Direction.SAME;
        }
        return pct > 0 ? Direction.UP : Direction.DOWN;
    }

    /**
     * V3 of {@link #judgeV2}: under 6 reps the app says drop one step and aim for 6, so doing that is a hold at
     * worst, never a slip.
     */
    public static Direction judgeV3(TopSet previous, TopSet current, Map<Long, Integer> repsAtWeight,
                                    boolean previousToppedOut) {
        Direction direction = judgeV2(previous, current, repsAtWeight, previousToppedOut);
        return direction == Direction.DOWN && loweredAsAdvised(previous, current) ? Direction.SAME : direction;
    }

    // ---- V4: a lift is coloured by its recent sessions, not by the last one alone

    /** A best is the best of the last 6 months, so a long cut or an injury does not leave a lift yellow for good. */
    public static final int BEST_WINDOW_DAYS = 182;
    /** Longer than this without the lift is a break: counting starts again on the first session back. */
    public static final int BREAK_DAYS = 28;
    public static final int MIN_SESSIONS = 3;
    /** Yellow comes at twice the usual wait between bests, never before 3 weeks or after 12. */
    public static final double PACE_FACTOR = 2;
    public static final int PACE_BESTS = 5;
    public static final double MIN_LIMIT_DAYS = 21;
    public static final double MAX_LIMIT_DAYS = 84;
    /** Until a lift has 3 waits to learn its pace from. */
    public static final double UNKNOWN_PACE_DAYS = 42;
    /** More than this much off the bar is a choice (a lighter week, a restart), not a slip. */
    public static final double LIGHTER_SHARE = 0.1;

    /** A set's weight and clean reps; seconds held per rep, or 0 when none was logged. */
    public record CleanSet(double weightKg, int reps, int holdSeconds) {
    }

    /** One session of a lift. */
    public record Session(LocalDate date, List<CleanSet> sets) {
    }

    /** sessionsSinceBest is null on the first log and just after a break. */
    public record Verdict(Direction direction, Integer sessionsSinceBest) {
    }

    /** A session as the V4 rules see it: heaviest weight with clean reps, the reps at it (most first), best estimated 1RM. */
    private record Effort(LocalDate date, double weightKg, List<Integer> reps, double oneRm, boolean toppedOut) {

        int topReps() {
            return reps.get(0);
        }

        int most(int count) {
            return reps.subList(0, count).stream().mapToInt(Integer::intValue).sum();
        }

        static Effort of(Session session) {
            boolean anyClean = session.sets().stream().anyMatch(s -> s.reps() > 0);
            double weight = session.sets().stream().filter(s -> !anyClean || s.reps() > 0)
                    .mapToDouble(CleanSet::weightKg).max().orElse(0);
            // Bodyweight sets have no load, so a rep counts for as many seconds as it was held.
            List<Integer> reps = session.sets().stream().filter(s -> s.weightKg() == weight)
                    .map(s -> weight > 0 ? s.reps() : s.reps() * Math.max(1, s.holdSeconds()))
                    .sorted(Comparator.reverseOrder()).toList();
            double oneRm = session.sets().stream()
                    .mapToDouble(s -> OneRMCalculator.estimate(s.weightKg(), s.reps())).max().orElse(0);
            boolean toppedOut = anyClean && session.sets().stream().allMatch(s -> s.reps() == 0 || s.reps() >= RANGE_TOP);
            return new Effort(session.date(), weight, reps, oneRm, toppedOut);
        }
    }

    /**
     * V4: judges every session of one lift done one way (oldest first).
     * <ul>
     *   <li>UP (green): a new best.</li>
     *   <li>SAME (no colour): a normal day, also a slightly worse one.</li>
     *   <li>HOLD (yellow): at least 3 sessions, and twice this lift's usual wait, without a new best.
     *       Beginners get there in 3 weeks, experienced lifters in up to 12.</li>
     *   <li>DOWN (red): clearly below the middle one of the three sessions before, twice in a row.</li>
     * </ul>
     */
    public static List<Verdict> judgeV4(List<Session> sessions) {
        return judgeAll(sessions, ProgressJudge::isBest);
    }

    /**
     * V5 of {@link #judgeV4}: the first time at a lighter weight has nothing at that weight to beat, so more reps
     * there are a best only when the estimated 1RM is one too. 55 kg x 10, then 50 kg x 12: not a best.
     */
    public static List<Verdict> judgeV5(List<Session> sessions) {
        return judgeAll(sessions, ProgressJudge::isBestV5);
    }

    private static List<Verdict> judgeAll(List<Session> sessions, BiPredicate<Effort, List<Effort>> beats) {
        List<Effort> efforts = sessions.stream().map(Effort::of).toList();
        List<Verdict> verdicts = new ArrayList<>();
        List<Long> waits = new ArrayList<>();
        int best = 0;
        int countFrom = 0;
        int back = 0;
        for (int i = 0; i < efforts.size(); i++) {
            if (i == 0) {
                verdicts.add(new Verdict(Direction.NEW, null));
                continue;
            }
            Effort now = efforts.get(i);
            if (days(efforts.get(i - 1), now) > BREAK_DAYS) {
                countFrom = i;
                back = i;
            }
            if (beats.test(now, efforts.subList(0, i).stream().filter(e -> days(e, now) <= BEST_WINDOW_DAYS).toList())) {
                if (countFrom == best) {
                    waits.add(days(efforts.get(best), now));
                }
                best = i;
                countFrom = i;
                verdicts.add(new Verdict(Direction.UP, 0));
                continue;
            }
            int since = i - countFrom;
            Integer sinceBest = countFrom > best && since < MIN_SESSIONS ? null : Integer.valueOf(i - best);
            Direction direction = Direction.SAME;
            if (since >= 2 && i - 4 >= back && slippedTwice(efforts, i)) {
                direction = Direction.DOWN;
            } else if (since >= MIN_SESSIONS && days(efforts.get(countFrom), now) >= limitDays(waits)) {
                direction = Direction.HOLD;
            }
            verdicts.add(new Verdict(direction, sinceBest));
        }
        return verdicts;
    }

    /** Days without a best before a lift turns yellow. waits: days between its bests so far. */
    static double limitDays(List<Long> waits) {
        if (waits.size() < 3) {
            return UNKNOWN_PACE_DAYS;
        }
        double usual = waits.subList(Math.max(0, waits.size() - PACE_BESTS), waits.size()).stream()
                .mapToLong(Long::longValue).average().orElse(0);
        return Math.min(MAX_LIMIT_DAYS, Math.max(MIN_LIMIT_DAYS, PACE_FACTOR * usual));
    }

    /** Heavier than ever for 6+ reps, more reps at this weight, more over the same number of sets, or a record estimated 1RM. */
    private static boolean isBest(Effort now, List<Effort> earlier) {
        if (now.topReps() <= 0 || earlier.isEmpty()) {
            return false;
        }
        if (now.topReps() >= RANGE_BOTTOM && earlier.stream().allMatch(e -> now.weightKg() > e.weightKg())) {
            return true;
        }
        if (now.oneRm() > 0 && earlier.stream().allMatch(e -> now.oneRm() > e.oneRm())) {
            return true;
        }
        List<Effort> atLeast = earlier.stream().filter(e -> e.weightKg() >= now.weightKg()).toList();
        if (atLeast.isEmpty() || atLeast.stream().anyMatch(e -> e.topReps() > now.topReps())) {
            return false;
        }
        if (atLeast.stream().allMatch(e -> now.topReps() > e.topReps())) {
            return true;
        }
        int sets = now.reps().size();
        return atLeast.stream().anyMatch(e -> e.reps().size() >= sets) && atLeast.stream().allMatch(e -> {
            int count = Math.min(sets, e.reps().size());
            int more = now.most(count) - e.most(count);
            return e.reps().size() >= sets ? more > 0 : more >= 0;
        });
    }

    private static boolean isBestV5(Effort now, List<Effort> earlier) {
        return isBest(now, earlier)
                && (earlier.stream().anyMatch(e -> sameWeight(e.weightKg(), now.weightKg()))
                || earlier.stream().allMatch(e -> now.weightKg() > e.weightKg())
                || earlier.stream().allMatch(e -> now.oneRm() > e.oneRm()));
    }

    private static boolean slippedTwice(List<Effort> efforts, int i) {
        List<Effort> before = new ArrayList<>(efforts.subList(i - 4, i - 1));
        before.sort(Comparator.comparingDouble(Effort::oneRm).thenComparingInt(Effort::topReps));
        Effort usual = before.get(1);
        return slipped(usual, efforts.get(i - 1)) && slipped(usual, efforts.get(i));
    }

    /** Clearly weaker than usual at about the same weight. Going heavier, or much lighter, is a choice and never a slip. */
    private static boolean slipped(Effort usual, Effort now) {
        if (now.weightKg() > usual.weightKg()
                || usual.weightKg() - now.weightKg() > usual.weightKg() * LIGHTER_SHARE) {
            return false;
        }
        if (usual.weightKg() == 0) {
            return usual.topReps() - now.topReps() >= 2 && now.topReps() < usual.topReps() * (1 - LIGHTER_SHARE);
        }
        return judgeV3(new TopSet(usual.weightKg(), usual.topReps()), new TopSet(now.weightKg(), now.topReps()),
                Collections.emptyMap(), usual.toppedOut()) == Direction.DOWN;
    }

    private static long days(Effort from, Effort to) {
        return ChronoUnit.DAYS.between(from.date(), to.date());
    }

    private static boolean loweredAsAdvised(TopSet previous, TopSet current) {
        long drop = grams(previous.weightKg()) - grams(current.weightKg());
        return previous.reps() < RANGE_BOTTOM && current.reps() >= RANGE_BOTTOM
                && drop > 0 && drop <= grams(weightStep(previous.weightKg()));
    }

    /** The app's weight jump: 2.5 kg on most lifts, less on light dumbbells and cables. */
    static double weightStep(double weightKg) {
        return weightKg >= 20 ? 2.5 : weightKg >= 8 ? 2 : 1;
    }

    static Direction byReps(int before, int now) {
        int diff = now - before;
        if (diff >= 1) {
            return Direction.UP;
        }
        return diff >= -1 ? Direction.SAME : Direction.DOWN;
    }

    public static long grams(double weightKg) {
        return Math.round(weightKg * 1000);
    }

    private static boolean sameWeight(double a, double b) {
        return grams(a) == grams(b);
    }
}
