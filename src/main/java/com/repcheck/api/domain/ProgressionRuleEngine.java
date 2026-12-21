package com.repcheck.api.domain;

import com.repcheck.api.domain.VolumeLandmarks.Landmarks;

/**
 * Decides whether next week's volume for a muscle should go up, hold or drop.
 * Rules are checked top to bottom; the first match wins.
 */
public final class ProgressionRuleEngine {

    /** Average lift change (percent) below this counts as a real drop. */
    public static final double DROP_THRESHOLD_PCT = -1.0;
    public static final double DELOAD_FACTOR = 0.6;
    public static final double INCREASE_FACTOR = 1.05;

    public enum Action { INCREASE, MAINTAIN, DELOAD }

    public record Recommendation(Action action, String reason, int suggestedSets) {
    }

    private ProgressionRuleEngine() {
    }

    /**
     * @param landmarks   MEV / MAV / MRV for the muscle
     * @param weeklySets  effective sets done this week
     * @param avgDeltaPct average 1RM change of this muscle's lifts this week, null if nothing to compare
     * @param tsbPct      TSB as percent of CTL, null while the baseline is still building
     */
    public static Recommendation recommend(Landmarks landmarks, double weeklySets,
                                           Double avgDeltaPct, Double tsbPct) {
        int done = (int) Math.round(weeklySets);

        if (weeklySets <= 0) {
            return new Recommendation(Action.INCREASE,
                    "No sets this week. Aim for at least " + landmarks.mev() + ".", landmarks.mev());
        }
        if (tsbPct != null && tsbPct < FatigueCalculator.OVERREACHING_PCT) {
            return new Recommendation(Action.DELOAD,
                    "Fatigue is well above your baseline. Cut volume for a week.", deload(weeklySets));
        }
        if (weeklySets > landmarks.mrv()) {
            return new Recommendation(Action.DELOAD,
                    "Above the most you can recover from (" + landmarks.mrv() + " sets).", landmarks.mav());
        }
        if (weeklySets < landmarks.mev()) {
            return new Recommendation(Action.INCREASE,
                    "Below the minimum that drives growth (" + landmarks.mev() + " sets).",
                    Math.min(landmarks.mev(), done + 2));
        }
        if (avgDeltaPct == null) {
            return new Recommendation(Action.MAINTAIN,
                    "Not enough history to compare yet. Repeat this week.", done);
        }
        if (avgDeltaPct < DROP_THRESHOLD_PCT) {
            if (weeklySets >= landmarks.mav()) {
                return new Recommendation(Action.DELOAD,
                        "Lifts dropped at high volume. Back off and recover.", deload(weeklySets));
            }
            return new Recommendation(Action.MAINTAIN,
                    "Lifts dipped. Hold volume and let strength come back.", done);
        }
        if (weeklySets < landmarks.mav()) {
            int more = (int) Math.max(Math.ceil(weeklySets * INCREASE_FACTOR), Math.floor(weeklySets) + 1);
            return new Recommendation(Action.INCREASE,
                    "Lifts are holding or rising and you have room to recover.",
                    Math.min(landmarks.mav(), more));
        }
        return new Recommendation(Action.MAINTAIN,
                "Productive volume, close to your ceiling. Push weight, not sets.", done);
    }

    // ------------------------------------------------------------------ V2

    /** Average lift change (percent) below this is a real drop; smaller dips are day-to-day noise (~4%). */
    public static final double DROP_THRESHOLD_V2_PCT = -3.0;
    /** Above this the muscle's lifts are clearly rising. */
    public static final double RISING_THRESHOLD_V2_PCT = 1.0;

    /**
     * V2: rising lifts keep the volume (it is working); flat lifts with room to recover add 1-2 sets;
     * only a real drop (more than 3%) at high volume deloads.
     */
    public static Recommendation recommendV2(Landmarks landmarks, double weeklySets, Double avgDeltaPct, Double tsbPct) {
        int done = (int) Math.round(weeklySets);
        int step = Math.max(1, Math.min(2, (int) Math.round(weeklySets * 0.10)));

        if (weeklySets <= 0) {
            if (landmarks.mev() <= 0) {
                return new Recommendation(Action.MAINTAIN, "No direct sets needed this week.", 0);
            }
            return new Recommendation(Action.INCREASE,
                    "No sets this week. Aim for at least " + landmarks.mev() + ".", landmarks.mev());
        }
        if (tsbPct != null && tsbPct < FatigueCalculator.OVERREACHING_PCT) {
            return new Recommendation(Action.DELOAD,
                    "Fatigue is well above your baseline. Cut volume for a week.", deload(weeklySets));
        }
        if (weeklySets > landmarks.mrv()) {
            return new Recommendation(Action.DELOAD,
                    "Above the most you can recover from (" + landmarks.mrv() + " sets).", landmarks.mav());
        }
        if (weeklySets < landmarks.mev()) {
            return new Recommendation(Action.INCREASE,
                    "Below the minimum that drives growth (" + landmarks.mev() + " sets).",
                    Math.min(landmarks.mev(), done + 2));
        }
        if (avgDeltaPct == null) {
            return new Recommendation(Action.MAINTAIN, "Not enough history to compare yet. Repeat this week.", done);
        }
        if (avgDeltaPct < DROP_THRESHOLD_V2_PCT) {
            if (weeklySets >= landmarks.mav()) {
                return new Recommendation(Action.DELOAD, "Lifts dropped at high volume. Back off and recover.", deload(weeklySets));
            }
            return new Recommendation(Action.MAINTAIN,
                    "Lifts dipped. Hold volume, rest longer between sets and sleep well.", done);
        }
        if (avgDeltaPct > RISING_THRESHOLD_V2_PCT) {
            return new Recommendation(Action.MAINTAIN, "Lifts are rising on this volume. Keep it and push weight.", done);
        }
        if (weeklySets < landmarks.mav()) {
            return new Recommendation(Action.INCREASE,
                    "Lifts have flattened and you have room to recover. Add " + step + (step == 1 ? " set." : " sets."),
                    done + step);
        }
        return new Recommendation(Action.MAINTAIN, "Productive volume, close to your ceiling. Push weight, not sets.", done);
    }

    /**
     * Shoulders, judged per delt head but shown as one: a deload on any head wins, then an increase, else hold.
     * Suggested sets are the shoulders' total adjusted by what the deciding head needs.
     */
    public static Recommendation recommendShouldersV2(double totalSets, double[] setsByHead, Double avgDeltaPct, Double tsbPct) {
        int total = (int) Math.round(totalSets);
        if (totalSets <= 0) {
            return recommendV2(VolumeLandmarks.forMuscle("SHOULDERS"), 0, avgDeltaPct, tsbPct);
        }
        Recommendation increase = null;
        DeltHeads.Head increaseHead = null;
        for (DeltHeads.Head head : DeltHeads.Head.values()) {
            double sets = setsByHead[head.ordinal()];
            Recommendation r = recommendV2(DeltHeads.landmarks(head), sets, avgDeltaPct, tsbPct);
            int change = r.suggestedSets() - (int) Math.round(sets);
            if (r.action() == Action.DELOAD) {
                String why = tsbPct != null && tsbPct < FatigueCalculator.OVERREACHING_PCT
                        ? r.reason()
                        : "Your " + DeltHeads.label(head) + " are getting more than they can recover from. Cut a few of those sets.";
                return new Recommendation(Action.DELOAD, why, Math.max(1, total + change));
            }
            if (r.action() == Action.INCREASE && increase == null) {
                increase = r;
                increaseHead = head;
            }
        }
        if (increase != null) {
            int change = Math.min(3, increase.suggestedSets() - (int) Math.round(setsByHead[increaseHead.ordinal()]));
            return new Recommendation(Action.INCREASE,
                    "Your " + DeltHeads.label(increaseHead) + " get little direct work. Add " + change + (change == 1 ? " set" : " sets")
                            + " for them.", total + change);
        }
        Recommendation overall = recommendV2(new Landmarks(0, Integer.MAX_VALUE, Integer.MAX_VALUE), totalSets, avgDeltaPct, tsbPct);
        return new Recommendation(Action.MAINTAIN,
                overall.action() == Action.MAINTAIN ? overall.reason() : "Each part of your shoulders is in a good range. Keep it.", total);
    }

    private static int deload(double weeklySets) {
        return Math.max(1, (int) Math.round(weeklySets * DELOAD_FACTOR));
    }
}
