package com.repcheck.api.dto;

import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class AdminDtos {

    private AdminDtos() {
    }

    public record AdminLoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    public record AdminLoginResponse(String token) {
    }

    public record DayCount(LocalDate date, long count) {
    }

    public record RecentUser(String displayName, String email, Instant joinedAt, long workouts, LocalDate lastWorkout) {
    }

    public record AdminStatsResponse(
            long totalUsers, long newToday, long newLast7Days, long newLast30Days,
            long activeLast7Days, long activeLast30Days,
            long totalWorkouts, long workoutsLast7Days, long watchSyncUsers,
            List<DayCount> signupsLast30Days, List<DayCount> workoutsLast30Days,
            List<RecentUser> recentUsers,
            long demoVisits, long demoVisitsLast7Days, List<DemoVisit> recentDemoVisits) {
    }

    public record DemoVisit(String name, Instant visitedAt) {
    }
}
