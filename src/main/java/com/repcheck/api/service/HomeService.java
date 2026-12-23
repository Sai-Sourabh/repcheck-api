package com.repcheck.api.service;

import com.repcheck.api.dto.ActivityDtos.StepsWeekResponse;
import com.repcheck.api.dto.ActivityDtos.StreaksResponse;
import com.repcheck.api.dto.AnalyticsDtos.HeatmapDay;
import com.repcheck.api.dto.AnalyticsDtos.LiftCard;
import com.repcheck.api.dto.AuthDtos.UserResponse;
import com.repcheck.api.dto.ExerciseDtos.ExerciseResponse;
import com.repcheck.api.dto.HealthDtos.SleepNightResponse;
import com.repcheck.api.dto.HealthDtos.SyncStatusResponse;
import com.repcheck.api.dto.HomeDtos.HomeResponse;
import com.repcheck.api.dto.TemplateDtos.TemplateResponse;
import com.repcheck.api.dto.WorkoutDtos.PageResponse;
import com.repcheck.api.dto.WorkoutDtos.PreviousPerformance;
import com.repcheck.api.dto.WorkoutDtos.WorkoutSummary;
import jakarta.annotation.PreDestroy;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the app needs to open, in one request. The database is a network trip away and one opening takes many trips,
 * so its answers are fetched side by side in a few lanes. Each lane has its own connection and transaction, and the
 * lanes of everyone opening the app together never take every connection: some stay free for saving a workout.
 */
@Service
public class HomeService {

    private static final int RECENT_WORKOUTS = 60;
    private static final int HEATMAP_DAYS = 371;
    private static final int SLEEP_DAYS = 60;
    private static final int CONNECTIONS_KEPT_FREE = 2;

    private final UserService users;
    private final TemplateService templates;
    private final WorkoutService workouts;
    private final AnalyticsService analytics;
    private final StreakService streaks;
    private final CardioService cardio;
    private final HealthSyncService health;
    private final ExerciseService exercises;
    private final TransactionTemplate readOnly;
    private final ExecutorService lanes;

    public HomeService(UserService users, TemplateService templates, WorkoutService workouts,
                       AnalyticsService analytics, StreakService streaks, CardioService cardio,
                       HealthSyncService health, ExerciseService exercises, PlatformTransactionManager transactions,
                       @Value("${spring.datasource.hikari.maximum-pool-size}") int connections) {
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
        this.lanes = Executors.newFixedThreadPool(Math.max(1, connections - CONNECTIONS_KEPT_FREE),
                new CustomizableThreadFactory("home-"));
    }

    private record Training(UserResponse me, PageResponse<WorkoutSummary> recent, StepsWeekResponse steps) {
    }

    private record Lifting(List<LiftCard> lifts, List<HeatmapDay> heatmap, List<PreviousPerformance> previous) {
    }

    private record Extras(List<TemplateResponse> templates, SyncStatusResponse sync, List<ExerciseResponse> exercises,
                          List<SleepNightResponse> sleep) {
    }

    /** @param exerciseIds for the part "previous": the exercises to look up last time's sets for */
    public HomeResponse get(UUID userId, Set<String> parts, List<UUID> exerciseIds) {
        // Streaks score finished weeks as they are read, so they need a transaction that can write: their own.
        CompletableFuture<StreaksResponse> streak = parts.contains("streaks")
                ? CompletableFuture.supplyAsync(() -> streaks.get(userId), lanes)
                : CompletableFuture.completedFuture(null);
        CompletableFuture<Training> training = lane(parts, Set.of("me", "recent", "steps"), () -> new Training(
                part(parts, "me", () -> users.me(userId)),
                part(parts, "recent", () -> workouts.list(userId, 0, RECENT_WORKOUTS)),
                part(parts, "steps", () -> cardio.stepsWeek(userId, null))));
        CompletableFuture<Lifting> lifting = lane(parts, Set.of("lifts", "heatmap", "previous"), () -> new Lifting(
                part(parts, "lifts", () -> analytics.lifts(userId)),
                part(parts, "heatmap", () -> analytics.heatmap(userId, HEATMAP_DAYS)),
                part(parts, "previous", () -> workouts.previous(userId, exerciseIds == null ? List.of() : exerciseIds))));
        CompletableFuture<Extras> extras = lane(parts, Set.of("templates", "sync", "exercises", "sleep"),
                () -> new Extras(
                        part(parts, "templates", () -> templates.list(userId)),
                        part(parts, "sync", () -> health.status(userId)),
                        part(parts, "exercises", () -> exercises.list(userId, null, null)),
                        part(parts, "sleep", () -> health.sleep(userId, SLEEP_DAYS))));
        Training t = answer(training);
        Lifting l = answer(lifting);
        Extras e = answer(extras);
        return new HomeResponse(t.me(), e.templates(), t.recent(), l.lifts(), answer(streak), l.heatmap(), e.sync(),
                e.exercises(), t.steps(), e.sleep(), l.previous());
    }

    @PreDestroy
    void close() {
        lanes.shutdown();
    }

    /** A lane nobody asked for takes no thread and no connection: its answers are all empty. */
    private <T> CompletableFuture<T> lane(Set<String> wanted, Set<String> mine, Supplier<T> answers) {
        return Collections.disjoint(wanted, mine)
                ? CompletableFuture.completedFuture(answers.get())
                : CompletableFuture.supplyAsync(() -> readOnly.execute(tx -> answers.get()), lanes);
    }

    /** Waits for a lane, and passes on its own error (such as "Account no longer exists") instead of a wrapped one. */
    private static <T> T answer(CompletableFuture<T> lane) {
        try {
            return lane.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException own) {
                throw own;
            }
            throw ex;
        }
    }

    private static <T> T part(Set<String> parts, String name, Supplier<T> answer) {
        return parts.contains(name) ? answer.get() : null;
    }
}
