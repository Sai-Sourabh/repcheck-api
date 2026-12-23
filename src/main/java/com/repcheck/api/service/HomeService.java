package com.repcheck.api.service;

import com.repcheck.api.dto.ActivityDtos.StreaksResponse;
import com.repcheck.api.dto.HomeDtos.HomeResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the app needs to open, in one go: one token check, one database connection and one transaction instead of
 * one for each answer. On a small server the waiting between requests costs more than the answers do.
 */
@Service
public class HomeService {

    private static final int RECENT_WORKOUTS = 60;
    private static final int HEATMAP_DAYS = 371;
    private static final int SLEEP_DAYS = 60;

    private final UserService users;
    private final TemplateService templates;
    private final WorkoutService workouts;
    private final AnalyticsService analytics;
    private final StreakService streaks;
    private final CardioService cardio;
    private final HealthSyncService health;
    private final ExerciseService exercises;
    private final TransactionTemplate readOnly;

    public HomeService(UserService users, TemplateService templates, WorkoutService workouts,
                       AnalyticsService analytics, StreakService streaks, CardioService cardio,
                       HealthSyncService health, ExerciseService exercises, PlatformTransactionManager transactions) {
        this.users = users;
        this.templates = templates;
        this.workouts = workouts;
        this.analytics = analytics;
        this.streaks = streaks;
        this.cardio = cardio;
        this.health = health;
        this.exercises = exercises;
        this.readOnly = new TransactionTemplate(transactions);
        this.readOnly.setReadOnly(true);
    }

    /** @param exerciseIds for the part "previous": the exercises to look up last time's sets for */
    public HomeResponse get(UUID userId, Set<String> parts, List<UUID> exerciseIds) {
        // Streaks score finished weeks as they are read, so they can't be part of the read-only transaction.
        StreaksResponse streak = part(parts, "streaks", () -> streaks.get(userId));
        return readOnly.execute(tx -> new HomeResponse(
                part(parts, "me", () -> users.me(userId)),
                part(parts, "templates", () -> templates.list(userId)),
                part(parts, "recent", () -> workouts.list(userId, 0, RECENT_WORKOUTS)),
                part(parts, "lifts", () -> analytics.lifts(userId)),
                streak,
                part(parts, "heatmap", () -> analytics.heatmap(userId, HEATMAP_DAYS)),
                part(parts, "sync", () -> health.status(userId)),
                part(parts, "exercises", () -> exercises.list(userId, null, null)),
                part(parts, "steps", () -> cardio.stepsWeek(userId, null)),
                part(parts, "sleep", () -> health.sleep(userId, SLEEP_DAYS)),
                part(parts, "previous", () -> workouts.previous(userId, exerciseIds == null ? List.of() : exerciseIds))));
    }

    private static <T> T part(Set<String> parts, String name, Supplier<T> answer) {
        return parts.contains(name) ? answer.get() : null;
    }
}
