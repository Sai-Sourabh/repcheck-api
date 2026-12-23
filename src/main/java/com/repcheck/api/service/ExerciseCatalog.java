package com.repcheck.api.service;

import com.repcheck.api.entity.Exercise;
import com.repcheck.api.repository.ExerciseRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Exercises by id, with the built-in ones kept in memory: they are the same for everyone and only change with a
 * release, yet almost every screen needs their names. Your own exercises still come from the database, so with
 * several servers nothing here goes stale. Treat what it returns as read-only: the built-in ones are shared.
 */
@Component
public class ExerciseCatalog {

    private final ExerciseRepository exercises;
    private volatile Map<UUID, Exercise> builtIn = Map.of();

    public ExerciseCatalog(ExerciseRepository exercises) {
        this.exercises = exercises;
    }

    public Map<UUID, Exercise> byId(Collection<UUID> ids) {
        Map<UUID, Exercise> known = builtIn();
        Map<UUID, Exercise> found = new HashMap<>();
        List<UUID> others = new ArrayList<>();
        for (UUID id : ids) {
            Exercise exercise = known.get(id);
            if (exercise == null) {
                others.add(id);
            } else {
                found.put(id, exercise);
            }
        }
        if (!others.isEmpty()) {
            exercises.findAllById(others).forEach(e -> found.put(e.getId(), e));
        }
        return found;
    }

    /** Built-in exercises plus the user's own, by name. */
    public List<Exercise> visibleTo(UUID userId) {
        return exercises.existsByCustomTrueAndCreatedBy(userId)
                ? exercises.findVisibleTo(userId) : List.copyOf(builtIn().values());
    }

    private Map<UUID, Exercise> builtIn() {
        if (builtIn.isEmpty()) {
            Map<UUID, Exercise> loaded = new LinkedHashMap<>();
            exercises.findByCustomFalseOrderByName().forEach(e -> loaded.put(e.getId(), e));
            builtIn = loaded;
        }
        return builtIn;
    }
}
