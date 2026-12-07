package com.repcheck.api.repository;

import com.repcheck.api.entity.SyncKey;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SyncKeyRepository extends JpaRepository<SyncKey, UUID> {

    Optional<SyncKey> findByKeyHash(String keyHash);
}
