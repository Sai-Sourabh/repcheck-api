package com.repcheck.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.repcheck.api.domain.SleepScorer.Night;
import com.repcheck.api.domain.SleepScorer.Sample;
import com.repcheck.api.domain.SleepScorer.Stage;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SleepScorerTest {

    private static OffsetDateTime at(String isoLocal) {
        return OffsetDateTime.parse(isoLocal + ":00+05:30");
    }

    private static Sample s(String from, String to, Stage stage) {
        return new Sample(at(from), at(to), stage);
    }

    @Test
    void parsesAppleAndHealthConnectStageNames() {
        assertThat(SleepScorer.parseStage("In Bed")).isEqualTo(Stage.IN_BED);
        assertThat(SleepScorer.parseStage("Core")).isEqualTo(Stage.LIGHT);
        assertThat(SleepScorer.parseStage("REM")).isEqualTo(Stage.REM);
        assertThat(SleepScorer.parseStage("AWAKE_IN_BED")).isEqualTo(Stage.AWAKE);
        assertThat(SleepScorer.parseStage("5")).isEqualTo(Stage.DEEP);
        assertThat(SleepScorer.parseStage("OUT_OF_BED")).isNull();
        assertThat(SleepScorer.parseStage("Schlafen")).isNull();
    }

    @Test
    void buildsOneStagedNightDatedByTheWakeUpDay() {
        List<Sample> samples = List.of(
                s("2026-12-06T23:30", "2026-12-07T01:30", Stage.LIGHT),
                s("2026-12-07T01:30", "2026-12-07T03:00", Stage.DEEP),
                s("2026-12-07T03:00", "2026-12-07T03:20", Stage.AWAKE),
                s("2026-12-07T03:20", "2026-12-07T05:20", Stage.LIGHT),
                s("2026-12-07T05:20", "2026-12-07T07:00", Stage.REM));
        List<Night> nights = SleepScorer.nights(samples);
        assertThat(nights).hasSize(1);
        Night night = nights.get(0);
        assertThat(night.date()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(night.asleepMinutes()).isEqualTo(430); // 7 h 30 min minus 20 min awake
        assertThat(night.awakeMinutes()).isEqualTo(20);
        assertThat(night.deepMinutes()).isEqualTo(90);
        assertThat(night.remMinutes()).isEqualTo(100);
        assertThat(night.lightMinutes()).isEqualTo(240);
        assertThat(SleepScorer.band(night.score())).isEqualTo("GOOD");
    }

    @Test
    void overlappingPhoneAndWatchSamplesCountOnce() {
        List<Sample> samples = List.of(
                s("2026-12-06T23:00", "2026-12-07T07:00", Stage.IN_BED),
                s("2026-12-06T23:30", "2026-12-07T06:30", Stage.ASLEEP),
                s("2026-12-07T02:00", "2026-12-07T02:30", Stage.AWAKE));
        Night night = SleepScorer.nights(samples).get(0);
        assertThat(night.asleepMinutes()).isEqualTo(390);
        assertThat(night.awakeMinutes()).isEqualTo(30);
        assertThat(night.deepMinutes()).isNull();
    }

    @Test
    void inBedOnlyCountsAsSleepAndNapsLoseToTheNight() {
        List<Sample> samples = new ArrayList<>(List.of(
                s("2026-12-06T23:00", "2026-12-07T06:00", Stage.IN_BED),
                s("2026-12-07T14:00", "2026-12-07T14:40", Stage.ASLEEP),
                s("2026-12-07T23:50", "2026-12-08T05:00", Stage.ASLEEP)));
        List<Night> nights = SleepScorer.nights(samples);
        assertThat(nights).extracting(Night::date)
                .containsExactly(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 8));
        assertThat(nights.get(0).asleepMinutes()).isEqualTo(420);
        assertThat(nights.get(1).asleepMinutes()).isEqualTo(310);
    }

    @Test
    void scoresLengthEfficiencyAndDepth() {
        assertThat(SleepScorer.score(450, 20, 180)).isEqualTo(100);      // 7.5 h, settled, 40% deep+REM
        assertThat(SleepScorer.band(SleepScorer.score(390, 30, 140))).isEqualTo("GOOD");
        assertThat(SleepScorer.band(SleepScorer.score(360, 30, 120))).isEqualTo("OKAY");
        assertThat(SleepScorer.band(SleepScorer.score(300, 60, 80))).isEqualTo("BAD");
        assertThat(SleepScorer.score(450, 20, null)).isEqualTo(90);      // no stages: neutral depth
        assertThat(SleepScorer.score(660, 20, 260)).isEqualTo(80);       // 11 h: length tapers to 40
    }
}
