package com.repcheck.api.security;

import com.repcheck.api.exception.ApiException;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Stops one visitor from using up the day's emails. Generous, because phones on one network share an address. */
@Component
public class SendLimiter {

    static final int MAX_AN_HOUR = 20;
    private static final long HOUR_MS = 60 * 60 * 1000;

    private final Map<String, Deque<Long>> asked = new ConcurrentHashMap<>();
    private final Clock clock;

    public SendLimiter(Clock clock) {
        this.clock = clock;
    }

    /** address: as reported by the host's proxy. Without one there is nothing to tell visitors apart by. */
    public void check(String address) {
        if (address == null || address.isBlank()) {
            return;
        }
        long now = clock.millis();
        asked.values().removeIf(times -> {
            synchronized (times) {
                return times.isEmpty() || now - times.peekLast() > HOUR_MS;
            }
        });
        Deque<Long> times = asked.computeIfAbsent(address, a -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > HOUR_MS) {
                times.pollFirst();
            }
            if (times.size() >= MAX_AN_HOUR) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many tries from here. Wait an hour and try again.");
            }
            times.addLast(now);
        }
    }
}
