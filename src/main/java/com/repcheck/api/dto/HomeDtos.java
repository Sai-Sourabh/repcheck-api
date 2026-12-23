package com.repcheck.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.repcheck.api.dto.ActivityDtos.StepsWeekResponse;
import com.repcheck.api.dto.ActivityDtos.StreaksResponse;
import com.repcheck.api.dto.AnalyticsDtos.HeatmapDay;
import com.repcheck.api.dto.AnalyticsDtos.LiftCard;
import com.repcheck.api.dto.AuthDtos.UserResponse;
import com.repcheck.api.dto.ExerciseDtos.ExerciseResponse;
import com.repcheck.api.dto.HealthDtos.SleepNightResponse;
import com.repcheck.api.dto.HealthDtos.SyncStatusResponse;
import com.repcheck.api.dto.TemplateDtos.TemplateResponse;
import com.repcheck.api.dto.WorkoutDtos.PageResponse;
import com.repcheck.api.dto.WorkoutDtos.PreviousPerformance;
import com.repcheck.api.dto.WorkoutDtos.WorkoutSummary;
import java.util.List;

public final class HomeDtos {

    private HomeDtos() {
    }

    /** Several answers in one. Each is what its own endpoint returns; the parts not asked for are left out. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HomeResponse(UserResponse me, List<TemplateResponse> templates, PageResponse<WorkoutSummary> recent,
                               List<LiftCard> lifts, StreaksResponse streaks, List<HeatmapDay> heatmap,
                               SyncStatusResponse sync, List<ExerciseResponse> exercises, StepsWeekResponse steps,
                               List<SleepNightResponse> sleep, List<PreviousPerformance> previous) {
    }
}
