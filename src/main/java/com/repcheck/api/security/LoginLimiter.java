package com.repcheck.api.security;

import com.repcheck.api.exception.ApiException;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Stops password guessing. The tight limit is per account and visitor, so a stranger's guesses
 * don't lock the owner out; the two loose ones catch one visitor trying many accounts, and many
 * visitors trying one.
 */
@Component
public class LoginLimiter {

    static final int MAX_FOR_VISITOR_ON_ACCOUNT = 10;
    static final int MAX_FOR_VISITOR = 50;
    static final int MAX_FOR_ACCOUNT = 100;
    private static final long WINDOW_MS = 15 * 60 * 1000;

    /** Either part is null when the limit doesn't look at it. */
    private record Key(String email, String address) {
    }

    private final Map<Key, Deque<Long>> tries = new HashMap<>();
    private final Clock clock;

    public LoginLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts a try before the password is looked at, so many at once can't slip past.
     * Follow up with {@link #succeeded} or {@link #takeBack} unless it was wrong.
     */
    public synchronized void begin(String rawEmail, String address) {
        long now = clock.millis();
        tries.values().removeIf(times -> {
            while (!times.isEmpty() && now - times.peekFirst() >= WINDOW_MS) {
                times.pollFirst();
            }
            return times.isEmpty();
        });
        Map<Key, Integer> limits = limits(normalize(rawEmail), address);
        limits.forEach((key, max) -> {
            Deque<Long> times = tries.get(key);
            if (times != null && times.size() >= max) {
                long minutes = Math.max(1, (times.peekFirst() + WINDOW_MS - now + 59_999) / 60_000);
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many wrong passwords. Wait " + minutes
                        + (minutes == 1 ? " minute" : " minutes") + " and try again, or reset your password.");
            }
        });
        limits.keySet().forEach(key -> tries.computeIfAbsent(key, k -> new ArrayDeque<>()).addLast(now));
    }

    /** The right password: this try didn't count, and this visitor's slips on this account are forgotten. */
    public synchronized void succeeded(String rawEmail, String address) {
        takeBack(rawEmail, address);
        tries.remove(new Key(normalize(rawEmail), visitor(address)));
    }

    /** The password was never judged, because something broke first. */
    public synchronized void takeBack(String rawEmail, String address) {
        limits(normalize(rawEmail), address).keySet().forEach(key -> {
            Deque<Long> times = tries.get(key);
            if (times != null) {
                times.pollLast();
            }
        });
    }

    /** After a new password was set: old wrong tries say nothing about it. */
    public synchronized void passwordChanged(String rawEmail) {
        String email = normalize(rawEmail);
        tries.keySet().removeIf(key -> email.equals(key.email()));
    }

    private static Map<Key, Integer> limits(String email, String address) {
        Map<Key, Integer> limits = new LinkedHashMap<>();
        limits.put(new Key(email, visitor(address)), MAX_FOR_VISITOR_ON_ACCOUNT);
        limits.put(new Key(email, null), MAX_FOR_ACCOUNT);
        if (!visitor(address).isEmpty()) {
            limits.put(new Key(null, visitor(address)), MAX_FOR_VISITOR);
        }
        return limits;
    }

    private static String visitor(String address) {
        return address == null ? "" : address.trim();
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
