package com.repcheck.api.repository;

import com.repcheck.api.entity.SessionSet;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SessionSetRepository extends JpaRepository<SessionSet, UUID> {

    List<SessionSet> findBySessionIdOrderBySequenceAsc(UUID sessionId);

    List<SessionSet> findBySessionIdIn(Collection<UUID> sessionIds);

    @Query("select new com.repcheck.api.repository.SessionExerciseCount(s.sessionId, s.exerciseId, count(s)) "
            + "from SessionSet s where s.sessionId in :sessionIds group by s.sessionId, s.exerciseId")
    List<SessionExerciseCount> countBySession(@Param("sessionIds") Collection<UUID> sessionIds);

    @Modifying
    @Query("delete from SessionSet s where s.sessionId = :sessionId")
    void deleteBySessionId(@Param("sessionId") UUID sessionId);

    /** Every set the user has logged for one exercise, oldest session first. */
    @Query("select new com.repcheck.api.repository.SetWithSession("
            + "s.exerciseId, s.sessionId, w.sessionDate, w.createdAt, s.weightKg, s.reps, s.cleanReps, s.estimatedOneRm, s.holdSeconds, "
            + "s.grip, s.unilateral, s.sides) "
            + "from SessionSet s join WorkoutSession w on w.id = s.sessionId "
            + "where w.userId = :userId and s.exerciseId = :exerciseId "
            + "order by w.sessionDate asc, w.createdAt asc, s.sequence asc")
    List<SetWithSession> findForExercise(@Param("userId") UUID userId, @Param("exerciseId") UUID exerciseId);

    /** Every set the user has logged for several exercises in one query, oldest session first. */
    @Query("select new com.repcheck.api.repository.SetWithSession("
            + "s.exerciseId, s.sessionId, w.sessionDate, w.createdAt, s.weightKg, s.reps, s.cleanReps, s.estimatedOneRm, s.holdSeconds, "
            + "s.grip, s.unilateral, s.sides) "
            + "from SessionSet s join WorkoutSession w on w.id = s.sessionId "
            + "where w.userId = :userId and s.exerciseId in :exerciseIds "
            + "order by w.sessionDate asc, w.createdAt asc, s.sequence asc")
    List<SetWithSession> findForExercises(@Param("userId") UUID userId,
                                          @Param("exerciseIds") Collection<UUID> exerciseIds);

    @Query("select new com.repcheck.api.repository.SetWithExerciseName("
            + "e.name, e.muscleGroup, e.secondaryMuscles, e.category, s.weightKg, s.reps, s.sides) "
            + "from SessionSet s join WorkoutSession w on w.id = s.sessionId "
            + "join Exercise e on e.id = s.exerciseId "
            + "where w.userId = :userId and w.sessionDate between :from and :to")
    List<SetWithExerciseName> findWithExerciseV2(@Param("userId") UUID userId, @Param("from") LocalDate from,
                                                 @Param("to") LocalDate to);

    @Query("select new com.repcheck.api.repository.SetWithExercise("
            + "e.muscleGroup, e.secondaryMuscles, e.category, s.weightKg, s.reps) "
            + "from SessionSet s join WorkoutSession w on w.id = s.sessionId "
            + "join Exercise e on e.id = s.exerciseId "
            + "where w.userId = :userId and w.sessionDate between :from and :to")
    List<SetWithExercise> findWithExercise(@Param("userId") UUID userId, @Param("from") LocalDate from,
                                           @Param("to") LocalDate to);
}
