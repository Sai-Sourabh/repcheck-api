package com.repcheck.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class HealthDtos {

    private HealthDtos() {
    }

    /**
     * source: HEALTH_CONNECT or APPLE_HEALTH. Steps are daily totals; sleep is raw samples.
     * sleepScores (optional): the watch app's own score per night, keyed by wake-up date; it replaces
     * RepCheck's computed score for that night (Samsung Health sends these).
     */
    public record SyncRequest(
            @NotBlank String source,
            @Valid @Size(max = 62) List<StepsDay> steps,
            @Valid @Size(max = 5000) List<SleepSample> sleep,
            @Valid @Size(max = 62) List<SleepScoreDay> sleepScores,
            @Valid @Size(max = 62) List<WatchNight> watchNights) {

        public SyncRequest(String source, List<StepsDay> steps, List<SleepSample> sleep) {
            this(source, steps, sleep, null, null);
        }

        public SyncRequest(String source, List<StepsDay> steps, List<SleepSample> sleep, List<SleepScoreDay> sleepScores) {
            this(source, steps, sleep, sleepScores, null);
        }
    }

    /**
     * A night exactly as the watch app reports it (Samsung Health): stored as is, nothing recalculated.
     * date is the day the night ended; it replaces any night RepCheck worked out for that date.
     */
    public record WatchNight(
            @NotNull LocalDate date,
            @NotNull Instant bedTime,
            @NotNull Instant wakeTime,
            @Min(0) @Max(1440) int asleepMinutes,
            @Min(0) @Max(1440) int awakeMinutes,
            @Min(0) @Max(1440) Integer lightMinutes,
            @Min(0) @Max(1440) Integer deepMinutes,
            @Min(0) @Max(1440) Integer remMinutes,
            @Min(0) @Max(100) int score) {
    }

    public record SleepScoreDay(@NotNull LocalDate date, @Min(0) @Max(100) int score) {
    }

    public record StepsDay(@NotNull LocalDate date, @Min(0) @Max(200000) int count) {
    }

    /** stage: Apple ("Core", "Deep", "REM", "Awake", "Asleep", "In Bed") or Health Connect names/numbers. */
    public record SleepSample(@NotNull OffsetDateTime start, @NotNull OffsetDateTime end, @NotBlank String stage) {
    }

    public record SyncResponse(int stepsDays, int ignoredSamples, List<SleepNightResponse> nights) {
    }

    /** band: GOOD (green), OKAY (yellow), BAD (red). Stage minutes are null when the watch gave none. */
    public record SleepNightResponse(LocalDate date, int asleepMinutes, int awakeMinutes, Integer lightMinutes,
                                     Integer deepMinutes, Integer remMinutes, Instant bedTime, Instant wakeTime,
                                     int score, String band, String source) {
    }

    /** The key is shown once, when created. */
    public record SyncKeyResponse(String key, Instant createdAt) {
    }

    public record SyncStatusResponse(boolean hasKey, Instant keyCreatedAt, Instant keyLastUsedAt,
                                     LocalDate lastNight, String lastSource) {
    }
}
