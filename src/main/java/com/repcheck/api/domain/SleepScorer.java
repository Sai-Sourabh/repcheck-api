package com.repcheck.api.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns raw watch sleep samples (Health Connect stages or Apple Health sleep analysis)
 * into one night per wake-up date, and scores each night 0-100.
 *
 * Score: 60 for length (full marks at 7-9 h asleep), 15 for efficiency (time asleep out of
 * time in bed, full marks from 90%), 25 for deep + REM share (full marks from 40%). Without
 * stages the last part is a neutral 15. Bands: GOOD from 85, OKAY from 70, BAD below.
 */
public final class SleepScorer {

    /** Ordered by how much a minute trusts it when samples overlap: a staged minute beats a generic one. */
    public enum Stage { IN_BED, ASLEEP, AWAKE, LIGHT, REM, DEEP }

    public record Sample(OffsetDateTime start, OffsetDateTime end, Stage stage) {
    }

    public record Night(LocalDate date, OffsetDateTime bedTime, OffsetDateTime wakeTime, int asleepMinutes,
                        int awakeMinutes, Integer lightMinutes, Integer deepMinutes, Integer remMinutes, int score) {
    }

    /** A break longer than this between samples starts a new sleep session. */
    private static final Duration GAP = Duration.ofHours(3);
    private static final int MIN_ASLEEP_MINUTES = 30;
    private static final long MAX_SESSION_MINUTES = 24 * 60;

    public static final int GOOD = 85;
    public static final int OKAY = 70;

    private SleepScorer() {
    }

    /**
     * Apple values ("In Bed", "Asleep", "Awake", "Core", "Deep", "REM"), Health Connect names
     * (SLEEPING, LIGHT, AWAKE_IN_BED, ...) or its stage numbers (0-7). Returns null for
     * anything that is not sleep (out of bed) or not recognised.
     */
    public static Stage parseStage(String raw) {
        if (raw == null) {
            return null;
        }
        String key = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_|_$", "");
        return switch (key) {
            case "IN_BED", "INBED" -> Stage.IN_BED;
            case "ASLEEP", "ASLEEP_UNSPECIFIED", "SLEEPING", "UNKNOWN", "2", "0" -> Stage.ASLEEP;
            case "AWAKE", "AWAKE_IN_BED", "1", "7" -> Stage.AWAKE;
            case "CORE", "LIGHT", "ASLEEP_CORE", "4" -> Stage.LIGHT;
            case "DEEP", "ASLEEP_DEEP", "5" -> Stage.DEEP;
            case "REM", "ASLEEP_REM", "6" -> Stage.REM;
            default -> null;
        };
    }

    /** One night per wake-up date: the longest sleep session that ended that day (naps lose). */
    public static List<Night> nights(List<Sample> samples) {
        List<Sample> valid = new ArrayList<>();
        for (Sample s : samples) {
            if (s.start() != null && s.end() != null && s.stage() != null && s.end().isAfter(s.start())
                    && Duration.between(s.start(), s.end()).toMinutes() <= MAX_SESSION_MINUTES) {
                valid.add(s);
            }
        }
        valid.sort(Comparator.comparing(Sample::start));

        Map<LocalDate, Night> best = new LinkedHashMap<>();
        List<Sample> session = new ArrayList<>();
        OffsetDateTime sessionEnd = null;
        for (Sample s : valid) {
            if (sessionEnd != null && s.start().isAfter(sessionEnd.plus(GAP))) {
                keepLongest(best, night(session));
                session = new ArrayList<>();
                sessionEnd = null;
            }
            session.add(s);
            sessionEnd = sessionEnd == null || s.end().isAfter(sessionEnd) ? s.end() : sessionEnd;
        }
        keepLongest(best, night(session));
        List<Night> result = new ArrayList<>(best.values());
        result.sort(Comparator.comparing(Night::date));
        return result;
    }

    private static void keepLongest(Map<LocalDate, Night> best, Night night) {
        if (night == null) {
            return;
        }
        Night current = best.get(night.date());
        if (current == null || night.asleepMinutes() > current.asleepMinutes()) {
            best.put(night.date(), night);
        }
    }

    /** Minute by minute, so duplicate or overlapping samples (phone plus watch) are counted once. */
    private static Night night(List<Sample> session) {
        if (session.isEmpty()) {
            return null;
        }
        OffsetDateTime start = session.get(0).start().truncatedTo(ChronoUnit.MINUTES);
        OffsetDateTime end = start;
        for (Sample s : session) {
            end = s.end().isAfter(end) ? s.end() : end;
        }
        int length = (int) Math.min(MAX_SESSION_MINUTES, Duration.between(start, end).toMinutes());
        Stage[] minutes = new Stage[length];
        for (Sample s : session) {
            int from = (int) Math.max(0, Duration.between(start, s.start()).toMinutes());
            int to = (int) Math.min(length, Duration.between(start, s.end()).toMinutes());
            for (int m = from; m < to; m++) {
                if (minutes[m] == null || s.stage().ordinal() > minutes[m].ordinal()) {
                    minutes[m] = s.stage();
                }
            }
        }
        int[] count = new int[Stage.values().length];
        for (Stage stage : minutes) {
            if (stage != null) {
                count[stage.ordinal()]++;
            }
        }
        int light = count[Stage.LIGHT.ordinal()];
        int deep = count[Stage.DEEP.ordinal()];
        int rem = count[Stage.REM.ordinal()];
        int awake = count[Stage.AWAKE.ordinal()];
        int asleep = count[Stage.ASLEEP.ordinal()] + light + deep + rem;
        if (asleep == 0) {
            // Older Apple data has only "In Bed": treat it as sleep.
            asleep = count[Stage.IN_BED.ordinal()];
        }
        if (asleep < MIN_ASLEEP_MINUTES) {
            return null;
        }
        boolean staged = light + deep + rem > 0;
        OffsetDateTime wake = start.plusMinutes(length);
        return new Night(wake.toLocalDate(), start, wake, asleep, awake,
                staged ? light : null, staged ? deep : null, staged ? rem : null,
                score(asleep, awake, staged ? deep + rem : null));
    }

    /** deepPlusRem is null when the watch gave no stages. */
    public static int score(int asleepMinutes, int awakeMinutes, Integer deepPlusRem) {
        double hours = asleepMinutes / 60.0;
        double length;
        if (hours < 7) {
            length = Math.max(0, 60 * (hours - 4.5) / 2.5);
        } else if (hours <= 9) {
            length = 60;
        } else {
            length = Math.max(40, 60 - (hours - 9) * 10);
        }
        double efficiency = (double) asleepMinutes / Math.max(1, asleepMinutes + awakeMinutes);
        double settled = clamp((efficiency - 0.75) / 0.15) * 15;
        double depth = deepPlusRem == null ? 15 : clamp(deepPlusRem / (asleepMinutes * 0.40)) * 25;
        return (int) Math.round(Math.max(0, Math.min(100, length + settled + depth)));
    }

    public static String band(int score) {
        return score >= GOOD ? "GOOD" : score >= OKAY ? "OKAY" : "BAD";
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
