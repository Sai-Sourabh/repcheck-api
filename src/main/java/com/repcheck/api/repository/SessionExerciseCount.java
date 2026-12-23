package com.repcheck.api.repository;

import java.util.UUID;

/** How many sets of one exercise a workout has. */
public record SessionExerciseCount(UUID sessionId, UUID exerciseId, Long sets) {
}
