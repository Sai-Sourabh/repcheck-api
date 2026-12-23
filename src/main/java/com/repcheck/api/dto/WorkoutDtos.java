package com.repcheck.api.dto;

import com.repcheck.api.domain.SetVariant;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WorkoutDtos {

    private WorkoutDtos() {
    }

    public record SetRequest(
            @NotNull UUID exerciseId,
            @PositiveOrZero @Max(1000) double weightKg,
            @Min(1) @Max(500) int reps,
            /** Reps done with good form. Leave out when every rep was clean. */
            @Min(0) @Max(500) Integer cleanReps,
            @PositiveOrZero Integer restSeconds,
            /** Seconds held per rep (or for the set, for a plank). Optional. */
            @Min(0) @Max(3600) Integer holdSeconds,
            /** Cable attachment and width, such as MAG_CLOSE. Optional. */
            @Pattern(regexp = SetVariant.GRIPS) String grip,
            /** One side at a time; weight and reps are per side. Optional. */
            Boolean unilateral) {
    }

    public record CreateWorkoutRequest(
            UUID templateId,
            @Size(max = 120) String name,
            LocalDate sessionDate,
            @PositiveOrZero @Max(1440) Integer durationMinutes,
            @Size(max = 2000) String notes,
            @NotEmpty @Valid List<SetRequest> sets) {
    }

    /** cleanReps is null when every rep was clean. estimatedOneRm is based on clean reps only. */
    public record SetResponse(int setNumber, double weightKg, int reps, Integer cleanReps,
                              double estimatedOneRm, Integer restSeconds, Integer holdSeconds,
                              String grip, boolean unilateral) {
    }

    /** One per exercise and variant: bar and MAG sets of the same lift are separate blocks with their own arrow. */
    public record ExerciseBlock(UUID exerciseId, String exerciseName, String muscleGroup, double bestOneRm,
                                Double deltaPct, String deltaDirection, Integer sessionsSinceBest,
                                boolean pr, Double formPct, String grip, boolean unilateral, List<SetResponse> sets) {
    }

    public record WorkoutDetail(UUID id, String name, LocalDate sessionDate, Integer durationMinutes,
                                String notes, double totalVolumeKg, UUID templateId,
                                List<ExerciseBlock> exercises) {
    }

    /** setsByMuscle: how many sets went to each muscle group, so a week can be summed up without opening every workout. */
    public record WorkoutSummary(UUID id, String name, LocalDate sessionDate, Integer durationMinutes,
                                 double totalVolumeKg, int exerciseCount, int setCount,
                                 int upCount, int downCount, int prCount, Map<String, Integer> setsByMuscle) {
    }

    public record TopSetResponse(double weightKg, int reps) {
    }

    /**
     * Last time an exercise was done with one grip (or one side at a time).
     * topSets = clean reps the last time each weight was the top set, so the live colour matches the saved one.
     */
    public record VariantPerformance(String grip, boolean unilateral, LocalDate sessionDate, List<SetResponse> sets,
                                     List<TopSetResponse> topSets) {
    }

    /** What the user did last time on an exercise, shown as a hint while logging. sets = that whole session. */
    public record PreviousPerformance(UUID exerciseId, LocalDate sessionDate, double bestOneRm,
                                      List<SetResponse> sets, List<VariantPerformance> variants) {
    }

    public record PageResponse<T>(List<T> items, int page, int size, long total) {
    }
}
