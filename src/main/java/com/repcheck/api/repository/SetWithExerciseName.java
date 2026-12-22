package com.repcheck.api.repository;

/** A logged set with its exercise's name and muscles (the name tells the delt head apart). */
public record SetWithExerciseName(String exerciseName, String muscleGroup, String secondaryMuscles, String category,
                                  Double weightKg, Integer reps, Integer sides) {
}
