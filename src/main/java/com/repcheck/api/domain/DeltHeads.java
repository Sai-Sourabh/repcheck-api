package com.repcheck.api.domain;

import java.util.Locale;

/**
 * Shoulders are shown as one muscle, but volume is judged per delt head: lateral raises are side delts,
 * rear-delt flyes and face pulls are rear delts, presses and front raises are front delts.
 * As a secondary muscle, pressing counts toward the front delts and pulling toward the rear delts.
 */
public final class DeltHeads {

    public enum Head { FRONT, SIDE, REAR }

    // Rules of thumb (sets a week). Front delts get a lot from pressing, so they need no direct minimum.
    public static final VolumeLandmarks.Landmarks FRONT = new VolumeLandmarks.Landmarks(0, 12, 22);
    public static final VolumeLandmarks.Landmarks SIDE = new VolumeLandmarks.Landmarks(8, 20, 26);
    public static final VolumeLandmarks.Landmarks REAR = new VolumeLandmarks.Landmarks(6, 16, 24);

    private DeltHeads() {
    }

    public static VolumeLandmarks.Landmarks landmarks(Head head) {
        switch (head) {
            case SIDE:
                return SIDE;
            case REAR:
                return REAR;
            default:
                return FRONT;
        }
    }

    /** Head trained when Shoulders is the exercise's main muscle. */
    public static Head primary(String exerciseName) {
        String name = exerciseName == null ? "" : exerciseName.toLowerCase(Locale.ROOT);
        if (name.contains("rear") || name.contains("reverse") || name.contains("face pull")) {
            return Head.REAR;
        }
        if (name.contains("lateral") || name.contains("side raise") || name.contains("upright row") || name.contains("y raise")) {
            return Head.SIDE;
        }
        return Head.FRONT;
    }

    /** Head trained when Shoulders is only a secondary muscle: pulling hits the rear, everything else the front. */
    public static Head secondary(String category) {
        return "PULL".equalsIgnoreCase(category) ? Head.REAR : Head.FRONT;
    }

    public static String label(Head head) {
        switch (head) {
            case SIDE:
                return "side delts";
            case REAR:
                return "rear delts";
            default:
                return "front delts";
        }
    }
}
