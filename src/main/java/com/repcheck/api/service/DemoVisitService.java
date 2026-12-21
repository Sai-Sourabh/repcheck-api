package com.repcheck.api.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Records who opened the demo. Anyone can call it, so each address gets a few a hour. */
@Service
public class DemoVisitService {

    static final int PER_ADDRESS_PER_HOUR = 10;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public DemoVisitService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Returns false when this address has already opened the demo too often this hour. */
    public boolean record(String name, String address) {
        Instant now = Instant.now(clock);
        Deque<Instant> times = recent.computeIfAbsent(address == null ? "?" : address, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst().isBefore(now.minus(Duration.ofHours(1)))) {
                times.pollFirst();
            }
            if (times.size() >= PER_ADDRESS_PER_HOUR) {
                return false;
            }
            times.addLast(now);
        }
        String clean = name.strip().replaceAll("\\s+", " ");
        jdbc.update("INSERT INTO demo_visits (name, created_at) VALUES (?, ?)", clean, java.sql.Timestamp.from(now));
        return true;
    }
}
