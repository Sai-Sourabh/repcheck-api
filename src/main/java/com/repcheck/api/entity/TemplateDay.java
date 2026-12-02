package com.repcheck.api.entity;

import java.util.List;
import java.util.UUID;

/**
 * One day of a split, stored inside workout_templates.days (JSONB).
 * focus lists the muscle groups (CHEST, QUADS, ...) or movement categories
 * (PUSH, PULL, LEGS, CORE) the day trains; the exercise picker filters on it.
 * Days saved before focus existed read back with focus = null.
 */
public record TemplateDay(String name, List<String> focus, List<TemplateExercise> exercises) {

    public record TemplateExercise(UUID exerciseId, int targetSets, int targetReps) {
    }
}
