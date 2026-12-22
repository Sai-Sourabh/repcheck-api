package com.repcheck.api.domain;

import com.repcheck.api.domain.OneRMCalculator.Direction;
import java.util.Map;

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
