package com.repcheck.api.job;

import com.repcheck.api.repository.ExerciseHistoryRepository;
import com.repcheck.api.repository.UserExercise;
import com.repcheck.api.service.HistoryService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * After a change to the progress rules, recolours past workouts once so old and new follow the same rules.
 * Only history rows are recalculated; the logged sets are never touched. Nothing to do on later starts.
 */
@Component
public class RejudgeOnStart {

    private static final Logger log = LoggerFactory.getLogger(RejudgeOnStart.class);

    private final ExerciseHistoryRepository histories;
    private final HistoryService historyService;

    public RejudgeOnStart(ExerciseHistoryRepository histories, HistoryService historyService) {
        this.histories = histories;
        this.historyService = historyService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        Map<UUID, List<UUID>> exercisesByUser = new LinkedHashMap<>();
        for (UserExercise stale : histories.findJudgedBefore(HistoryService.RULES_VERSION)) {
            exercisesByUser.computeIfAbsent(stale.userId(), k -> new ArrayList<>()).add(stale.exerciseId());
        }
        int done = 0;
        for (Map.Entry<UUID, List<UUID>> entry : exercisesByUser.entrySet()) {
            try {
                historyService.rebuildAll(entry.getKey(), entry.getValue());
                done++;
            } catch (RuntimeException ex) {
                // The old colours stay and the next start tries again.
                log.warn("Rejudging history failed for user {}", entry.getKey(), ex);
            }
        }
        if (!exercisesByUser.isEmpty()) {
            log.info("Rejudged history with rules v{} for {} of {} users", HistoryService.RULES_VERSION, done,
                    exercisesByUser.size());
        }
    }
}
