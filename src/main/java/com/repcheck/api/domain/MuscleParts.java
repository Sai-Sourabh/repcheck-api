package com.repcheck.api.domain;

import java.util.Locale;
import java.util.Map;

/**
 * Each muscle is shown as one group, but its parts are told apart by exercise name so the app can point out
 * a part that gets no direct work (no upper chest, no lat work, no overhead triceps). Shoulders use
 * {@link DeltHeads}, which also decides volume. Only direct (primary) sets count.
 */
public final class MuscleParts {

    /** A gap is only worth mentioning once the muscle gets this many direct sets a week. */
    public static final double MIN_SETS_FOR_NOTE = 3;

    private MuscleParts() {
    }

    /** The part an exercise works within its main muscle, or null when the muscle isn't split. */
    public static String partOf(String muscleGroup, String exerciseName) {
        String n = exerciseName == null ? "" : exerciseName.toLowerCase(Locale.ROOT);
        switch (muscleGroup == null ? "" : muscleGroup) {
            case "CHEST":
                return n.contains("incline") || n.contains("low to high") || n.contains("landmine") ? "UPPER" : "MAIN";
            case "BACK":
                if (n.contains("pulldown") || n.contains("pull-up") || n.contains("pull up") || n.contains("chin")
                        || n.contains("pullover") || n.contains("lat ")) {
                    return "LATS";
                }
                if (n.contains("deadlift") || n.contains("extension") || n.contains("good morning")) {
                    return "LOWER";
                }
                return "UPPER";
            case "BICEPS":
                return n.contains("hammer") || n.contains("reverse") ? "BRACHIALIS" : "BICEPS";
            case "TRICEPS":
                return n.contains("overhead") || n.contains("skull") || n.contains("french") || n.contains("lying")
                        ? "LONG" : "OTHER";
            case "QUADS":
                return n.contains("leg extension") || n.contains("sissy") ? "EXTENSION" : "COMPOUND";
            case "HAMSTRINGS":
                return n.contains("curl") ? "CURL" : "HINGE";
            case "CALVES":
                return n.contains("seated") ? "SEATED" : "STANDING";
            default:
                return null;
        }
    }

    /** A short note about a part with no direct work, or null. directByPart: sets per part this week. */
    public static String note(String muscleGroup, double directSets, Map<String, Double> directByPart) {
        if (directSets < MIN_SETS_FOR_NOTE || directByPart == null) {
            return null;
        }
        switch (muscleGroup) {
            case "CHEST":
                return none(directByPart, "UPPER") ? "Upper chest needs incline work" : null;
            case "BACK":
                if (none(directByPart, "LATS")) {
                    return "Lats need pulldowns or pull-ups";
                }
                return none(directByPart, "UPPER") ? "Upper back needs rows" : null;
            case "BICEPS":
                return none(directByPart, "BRACHIALIS") ? "Add hammer curls for arm thickness" : null;
            case "TRICEPS":
                return none(directByPart, "LONG") ? "Long head needs overhead work" : null;
            case "QUADS":
                return none(directByPart, "EXTENSION") ? "Front of the thigh needs leg extensions" : null;
            case "HAMSTRINGS":
                if (none(directByPart, "CURL")) {
                    return "Hamstrings need leg curls too";
                }
                return none(directByPart, "HINGE") ? "Hamstrings need a hip hinge too" : null;
            case "CALVES":
                return none(directByPart, "SEATED") ? "Lower calf needs seated raises" : null;
            default:
                return null;
        }
    }

    /** Shoulders: name the delt head that is short of its minimum or over its ceiling. */
    public static String shoulderNote(double[] setsByHead) {
        for (DeltHeads.Head head : DeltHeads.Head.values()) {
            if (setsByHead[head.ordinal()] > DeltHeads.landmarks(head).mrv()) {
                return "Too much " + DeltHeads.label(head).replace("delts", "delt") + " work";
            }
        }
        for (DeltHeads.Head head : DeltHeads.Head.values()) {
            if (setsByHead[head.ordinal()] < DeltHeads.landmarks(head).mev()) {
                String label = DeltHeads.label(head);
                return Character.toUpperCase(label.charAt(0)) + label.substring(1) + " need more direct work";
            }
        }
        return null;
    }

    private static boolean none(Map<String, Double> byPart, String part) {
        Double sets = byPart.get(part);
        return sets == null || sets <= 0;
    }
}
