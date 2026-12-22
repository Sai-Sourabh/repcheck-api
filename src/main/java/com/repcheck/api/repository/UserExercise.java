package com.repcheck.api.repository;

import java.util.UUID;

/** One user's one exercise: the unit progress history is rebuilt in. */
public record UserExercise(UUID userId, UUID exerciseId) {
}
