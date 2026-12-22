package com.repcheck.api.repository;

import com.repcheck.api.entity.ExerciseHistory;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExerciseHistoryRepository extends JpaRepository<ExerciseHistory, UUID> {

    List<ExerciseHistory> findByUserIdAndExerciseIdOrderBySessionDateAsc(UUID userId, UUID exerciseId);

    List<ExerciseHistory> findByUserIdOrderBySessionDateAsc(UUID userId);

    List<ExerciseHistory> findBySessionIdIn(Collection<UUID> sessionIds);

    List<ExerciseHistory> findByUserIdAndSessionDateBetween(UUID userId, LocalDate from, LocalDate to);

    List<ExerciseHistory> findByUserIdAndExerciseIdInOrderBySessionDateAsc(UUID userId, Collection<UUID> exerciseIds);

    @Modifying
    @Query("delete from ExerciseHistory h where h.userId = :userId and h.exerciseId in :exerciseIds")
    void deleteForExercises(@Param("userId") UUID userId, @Param("exerciseIds") Collection<UUID> exerciseIds);

    @Modifying
    @Query("delete from ExerciseHistory h where h.userId = :userId and h.exerciseId = :exerciseId")
    void deleteForExercise(@Param("userId") UUID userId, @Param("exerciseId") UUID exerciseId);

    @Query("select distinct new com.repcheck.api.repository.UserExercise(h.userId, h.exerciseId) "
            + "from ExerciseHistory h where h.rulesVersion < :version")
    List<UserExercise> findJudgedBefore(@Param("version") int version);

    /** One rebuild at a time per user, until the transaction ends: two at once would leave duplicate rows. */
    @Query(value = "select 1 from pg_advisory_xact_lock(hashtext(:userId))", nativeQuery = true)
    Integer lockUser(@Param("userId") String userId);
}
