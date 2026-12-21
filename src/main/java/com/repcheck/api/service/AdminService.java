package com.repcheck.api.service;

import com.repcheck.api.dto.AdminDtos.AdminStatsResponse;
import com.repcheck.api.dto.AdminDtos.DayCount;
import com.repcheck.api.dto.AdminDtos.DemoVisit;
import com.repcheck.api.dto.AdminDtos.RecentUser;
import com.repcheck.api.exception.ApiException;
import com.repcheck.api.security.JwtService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AdminService {

    static final int MAX_FAILURES = 5;
    static final long LOCK_MS = 15 * 60 * 1000;

    private final JdbcTemplate jdbc;
    private final JwtService jwt;
    private final String username;
    private final String password;
    private final ZoneId zone;
    private final Clock clock;

    private int failures;
    private long lockedUntil;

    @Autowired
    public AdminService(JdbcTemplate jdbc, JwtService jwt,
                        @Value("${app.admin.username:}") String username,
                        @Value("${app.admin.password:}") String password,
                        @Value("${app.timezone}") String timezone) {
        this(jdbc, jwt, username, password, ZoneId.of(timezone), Clock.systemUTC());
    }

    AdminService(JdbcTemplate jdbc, JwtService jwt, String username, String password, ZoneId zone, Clock clock) {
        this.jdbc = jdbc;
        this.jwt = jwt;
        this.username = username == null ? "" : username;
        this.password = password == null ? "" : password;
        this.zone = zone;
        this.clock = clock;
    }

    /** Checks the admin login set on the server. Five wrong tries lock it for 15 minutes. */
    public synchronized String login(String user, String pass) {
        if (username.isBlank() || password.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Admin login is off. Set ADMIN_USERNAME and ADMIN_PASSWORD on the server.");
        }
        long now = clock.millis();
        if (now < lockedUntil) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many wrong tries. Wait 15 minutes and try again.");
        }
        // Check both so the time taken doesn't reveal which one was wrong.
        boolean ok = same(user, username) & same(pass, password);
        if (!ok) {
            failures++;
            if (failures >= MAX_FAILURES) {
                failures = 0;
                lockedUntil = now + LOCK_MS;
            }
            throw ApiException.unauthorized("Wrong admin username or password");
        }
        failures = 0;
        return jwt.generateAdmin();
    }

    public void requireAdmin(String authorization) {
        String token = authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7) : "";
        if (token.isEmpty() || !jwt.isAdmin(token)) {
            throw ApiException.unauthorized("Admin sign-in needed");
        }
    }

    public AdminStatsResponse stats() {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        Instant startToday = today.atStartOfDay(zone).toInstant();
        Instant start7 = today.minusDays(6).atStartOfDay(zone).toInstant();
        Instant start30 = today.minusDays(29).atStartOfDay(zone).toInstant();
        String tz = zone.getId();

        long total = count("SELECT count(*) FROM users");
        long newToday = count("SELECT count(*) FROM users WHERE created_at >= ?", java.sql.Timestamp.from(startToday));
        long new7 = count("SELECT count(*) FROM users WHERE created_at >= ?", java.sql.Timestamp.from(start7));
        long new30 = count("SELECT count(*) FROM users WHERE created_at >= ?", java.sql.Timestamp.from(start30));
        long active7 = count("SELECT count(DISTINCT user_id) FROM workout_sessions WHERE session_date >= ?", Date.valueOf(today.minusDays(6)));
        long active30 = count("SELECT count(DISTINCT user_id) FROM workout_sessions WHERE session_date >= ?", Date.valueOf(today.minusDays(29)));
        long workouts = count("SELECT count(*) FROM workout_sessions");
        long workouts7 = count("SELECT count(*) FROM workout_sessions WHERE session_date >= ?", Date.valueOf(today.minusDays(6)));
        long watch = count("SELECT count(DISTINCT user_id) FROM sleep_logs");

        List<DayCount> signups = fill(today, jdbc.query(
                "SELECT (created_at AT TIME ZONE ?)::date AS d, count(*) AS c FROM users WHERE created_at >= ? GROUP BY d",
                (rs, i) -> new DayCount(rs.getDate("d").toLocalDate(), rs.getLong("c")), tz, java.sql.Timestamp.from(start30)));
        List<DayCount> daily = fill(today, jdbc.query(
                "SELECT session_date AS d, count(*) AS c FROM workout_sessions WHERE session_date >= ? GROUP BY d",
                (rs, i) -> new DayCount(rs.getDate("d").toLocalDate(), rs.getLong("c")), Date.valueOf(today.minusDays(29))));

        List<RecentUser> recent = jdbc.query("""
                SELECT u.display_name, u.email, u.created_at, count(w.id) AS workouts, max(w.session_date) AS last_workout
                FROM users u LEFT JOIN workout_sessions w ON w.user_id = u.id
                GROUP BY u.id ORDER BY u.created_at DESC LIMIT 25
                """, (rs, i) -> new RecentUser(rs.getString("display_name"), rs.getString("email"),
                rs.getTimestamp("created_at").toInstant(), rs.getLong("workouts"),
                rs.getDate("last_workout") == null ? null : rs.getDate("last_workout").toLocalDate()));

        long demo = count("SELECT count(*) FROM demo_visits");
        long demo7 = count("SELECT count(*) FROM demo_visits WHERE created_at >= ?", java.sql.Timestamp.from(start7));
        List<DemoVisit> demoVisits = jdbc.query("SELECT name, created_at FROM demo_visits ORDER BY created_at DESC LIMIT 200",
                (rs, i) -> new DemoVisit(rs.getString("name"), rs.getTimestamp("created_at").toInstant()));

        return new AdminStatsResponse(total, newToday, new7, new30, active7, active30, workouts, workouts7, watch,
                signups, daily, recent, demo, demo7, demoVisits);
    }

    private long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    /** One entry per day for the last 30 days, zero where nothing happened. */
    private static List<DayCount> fill(LocalDate today, List<DayCount> rows) {
        Map<LocalDate, Long> byDay = new HashMap<>();
        rows.forEach(r -> byDay.put(r.date(), r.count()));
        List<DayCount> out = new ArrayList<>();
        for (int i = 29; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            out.add(new DayCount(d, byDay.getOrDefault(d, 0L)));
        }
        return out;
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(sha256(a == null ? "" : a), sha256(b));
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
