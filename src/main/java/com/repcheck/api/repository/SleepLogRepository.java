package com.repcheck.api.repository;

import com.repcheck.api.entity.SleepLog;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SleepLogRepository extends JpaRepository<SleepLog, UUID> {

    Optional<SleepLog> findByUserIdAndSleepDate(UUID userId, LocalDate sleepDate);

    List<SleepLog> findByUserIdAndSleepDateGreaterThanEqualOrderBySleepDateAsc(UUID userId, LocalDate from);

    Optional<SleepLog> findFirstByUserIdOrderByUpdatedAtDesc(UUID userId);
}
