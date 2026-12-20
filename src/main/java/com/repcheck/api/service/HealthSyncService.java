package com.repcheck.api.service;

import com.repcheck.api.domain.SleepScorer;
import com.repcheck.api.domain.SleepScorer.Night;
import com.repcheck.api.domain.SleepScorer.Sample;
import com.repcheck.api.domain.SleepScorer.Stage;
import com.repcheck.api.dto.HealthDtos.SleepNightResponse;
import com.repcheck.api.dto.HealthDtos.SleepSample;
import com.repcheck.api.dto.HealthDtos.SleepScoreDay;
import com.repcheck.api.dto.HealthDtos.WatchNight;
import com.repcheck.api.dto.HealthDtos.StepsDay;
import com.repcheck.api.dto.HealthDtos.SyncKeyResponse;
import com.repcheck.api.dto.HealthDtos.SyncRequest;
import com.repcheck.api.dto.HealthDtos.SyncResponse;
import com.repcheck.api.dto.HealthDtos.SyncStatusResponse;
import com.repcheck.api.entity.CardioSession;
import com.repcheck.api.entity.SleepLog;
import com.repcheck.api.entity.SyncKey;
import com.repcheck.api.exception.ApiException;
import com.repcheck.api.repository.CardioSessionRepository;
import com.repcheck.api.repository.SleepLogRepository;
import com.repcheck.api.repository.SyncKeyRepository;
import com.repcheck.api.repository.UserRepository;
import com.repcheck.api.security.AuthUser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Steps and sleep from a watch: Health Connect (Android app) or Apple Health (iPhone Shortcut). */
@Service
public class HealthSyncService {

    public static final Set<String> SOURCES = Set.of("HEALTH_CONNECT", "APPLE_HEALTH");
    private static final int MAX_DAYS_BACK = 60;
    private static final String KEY_PREFIX = "rck_";

    private final SleepLogRepository sleepLogs;
    private final CardioSessionRepository cardio;
    private final SyncKeyRepository keys;
    private final UserRepository users;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public HealthSyncService(SleepLogRepository sleepLogs, CardioSessionRepository cardio, SyncKeyRepository keys,
                             UserRepository users, Clock clock) {
        this.sleepLogs = sleepLogs;
        this.cardio = cardio;
        this.keys = keys;
        this.users = users;
        this.clock = clock;
    }

    /** Safe to send the same days again: each day's steps and each night are replaced, not added. */
    @Transactional
    public SyncResponse sync(UUID userId, SyncRequest request) {
        String source = request.source().trim().toUpperCase();
        if (!SOURCES.contains(source)) {
            throw ApiException.badRequest("source must be one of " + SOURCES);
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate earliest = today.minusDays(MAX_DAYS_BACK);
        // A day of slack for clients a timezone ahead of the server.
        LocalDate latest = today.plusDays(1);

        int stepsDays = 0;
        for (StepsDay day : request.steps() == null ? List.<StepsDay>of() : request.steps()) {
            if (day.date().isBefore(earliest) || day.date().isAfter(latest)) {
                continue;
            }
            cardio.deleteByUserIdAndSessionDateAndSource(userId, day.date(), source);
            cardio.flush();
            if (day.count() > 0) {
                CardioSession steps = new CardioSession();
                steps.setUserId(userId);
                steps.setSessionDate(day.date());
                steps.setActivityType("WALK");
                steps.setSteps(day.count());
                steps.setSource(source);
                cardio.save(steps);
            }
            stepsDays++;
        }

        List<Sample> samples = new ArrayList<>();
        int ignored = 0;
        for (SleepSample raw : request.sleep() == null ? List.<SleepSample>of() : request.sleep()) {
            Stage stage = SleepScorer.parseStage(raw.stage());
            if (stage == null) {
                ignored++;
            } else {
                samples.add(new Sample(raw.start(), raw.end(), stage));
            }
        }
        Map<LocalDate, Integer> watchScores = new HashMap<>();
        for (SleepScoreDay day : request.sleepScores() == null ? List.<SleepScoreDay>of() : request.sleepScores()) {
            watchScores.put(day.date(), day.score());
        }
        List<SleepNightResponse> nights = new ArrayList<>();
        Instant now = Instant.now(clock);
        Map<LocalDate, WatchNight> watchNights = new HashMap<>();
        for (WatchNight night : request.watchNights() == null ? List.<WatchNight>of() : request.watchNights()) {
            if (night.date().isBefore(earliest) || night.date().isAfter(latest)) {
                continue;
            }
            watchNights.put(night.date(), night);
            SleepLog log = sleepLogs.findByUserIdAndSleepDate(userId, night.date()).orElseGet(SleepLog::new);
            log.setUserId(userId);
            log.setSleepDate(night.date());
            log.setAsleepMinutes(night.asleepMinutes());
            log.setAwakeMinutes(night.awakeMinutes());
            log.setLightMinutes(night.lightMinutes());
            log.setDeepMinutes(night.deepMinutes());
            log.setRemMinutes(night.remMinutes());
            log.setBedTime(night.bedTime());
            log.setWakeTime(night.wakeTime());
            log.setScore(night.score());
            log.setSource(source);
            log.setUpdatedAt(now);
            nights.add(toResponse(sleepLogs.save(log)));
        }
        for (Night night : SleepScorer.nights(samples)) {
            if (night.date().isBefore(earliest) || night.date().isAfter(latest) || watchNights.containsKey(night.date())) {
                continue;
            }
            SleepLog log = sleepLogs.findByUserIdAndSleepDate(userId, night.date()).orElseGet(SleepLog::new);
            log.setUserId(userId);
            log.setSleepDate(night.date());
            log.setAsleepMinutes(night.asleepMinutes());
            log.setAwakeMinutes(night.awakeMinutes());
            log.setLightMinutes(night.lightMinutes());
            log.setDeepMinutes(night.deepMinutes());
            log.setRemMinutes(night.remMinutes());
            log.setBedTime(night.bedTime().toInstant());
            log.setWakeTime(night.wakeTime().toInstant());
            log.setScore(watchScores.getOrDefault(night.date(), night.score()));
            log.setSource(source);
            log.setUpdatedAt(now);
            nights.add(toResponse(sleepLogs.save(log)));
        }
        return new SyncResponse(stepsDays, ignored, nights);
    }

    @Transactional(readOnly = true)
    public List<SleepNightResponse> sleep(UUID userId, int days) {
        int window = Math.min(Math.max(days, 1), 400);
        return sleepLogs.findByUserIdAndSleepDateGreaterThanEqualOrderBySleepDateAsc(
                        userId, LocalDate.now(clock).minusDays(window - 1L)).stream()
                .map(HealthSyncService::toResponse)
                .toList();
    }

    /** Creates a new key, replacing any old one. The plain key is returned once and never stored. */
    @Transactional
    public SyncKeyResponse createKey(UUID userId) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String key = KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        SyncKey row = keys.findById(userId).orElseGet(SyncKey::new);
        row.setUserId(userId);
        row.setKeyHash(hash(key));
        row.setCreatedAt(Instant.now(clock));
        row.setLastUsedAt(null);
        keys.save(row);
        return new SyncKeyResponse(key, row.getCreatedAt());
    }

    @Transactional
    public void deleteKey(UUID userId) {
        keys.findById(userId).ifPresent(keys::delete);
    }

    @Transactional(readOnly = true)
    public SyncStatusResponse status(UUID userId) {
        Optional<SyncKey> key = keys.findById(userId);
        Optional<SleepLog> last = sleepLogs.findFirstByUserIdOrderByUpdatedAtDesc(userId);
        return new SyncStatusResponse(key.isPresent(), key.map(SyncKey::getCreatedAt).orElse(null),
                key.map(SyncKey::getLastUsedAt).orElse(null),
                last.map(SleepLog::getSleepDate).orElse(null), last.map(SleepLog::getSource).orElse(null));
    }

    /** For the sync endpoint only: who a key belongs to. */
    @Transactional
    public Optional<AuthUser> authenticate(String key) {
        if (key == null || !key.startsWith(KEY_PREFIX)) {
            return Optional.empty();
        }
        return keys.findByKeyHash(hash(key.trim())).flatMap(row -> {
            row.setLastUsedAt(Instant.now(clock));
            return users.findById(row.getUserId()).map(user -> new AuthUser(user.getId(), user.getEmail()));
        });
    }

    private static SleepNightResponse toResponse(SleepLog log) {
        return new SleepNightResponse(log.getSleepDate(), log.getAsleepMinutes(), log.getAwakeMinutes(),
                log.getLightMinutes(), log.getDeepMinutes(), log.getRemMinutes(), log.getBedTime(),
                log.getWakeTime(), log.getScore(), SleepScorer.band(log.getScore()), log.getSource());
    }

    private static String hash(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
