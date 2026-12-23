package com.repcheck.api.security;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Who has to sign in again: a password reset ends every sign-in from before it. Kept in memory so requests don't
 * each cost a database call. That is enough for one server; with several, the others would only learn on a restart.
 */
@Component
public class SessionGuard {

    private final Map<UUID, Instant> validFrom = new ConcurrentHashMap<>();

    public SessionGuard(JdbcTemplate jdbc) {
        jdbc.query("SELECT id, sessions_valid_from FROM users WHERE sessions_valid_from IS NOT NULL", rs -> {
            validFrom.put(rs.getObject("id", UUID.class), rs.getTimestamp("sessions_valid_from").toInstant());
        });
    }

    public void endSessionsBefore(UUID userId, Instant from) {
        validFrom.put(userId, from);
    }

    public boolean allows(UUID userId, Instant issuedAt) {
        Instant from = validFrom.get(userId);
        return from == null || (issuedAt != null && !issuedAt.isBefore(from));
    }
}
