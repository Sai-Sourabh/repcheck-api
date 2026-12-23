package com.repcheck.api.repository;

import com.repcheck.api.entity.Streak;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StreakRepository extends JpaRepository<Streak, UUID> {

    List<Streak> findByUserId(UUID userId);
}
