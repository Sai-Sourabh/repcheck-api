package com.repcheck.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One night of sleep, dated by the morning you woke up. Written only by a watch sync. */
@Entity
@Table(name = "sleep_logs")
@Getter
@Setter
@NoArgsConstructor
public class SleepLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "sleep_date", nullable = false)
    private LocalDate sleepDate;

    @Column(name = "asleep_minutes", nullable = false)
    private int asleepMinutes;

    @Column(name = "awake_minutes", nullable = false)
    private int awakeMinutes;

    @Column(name = "light_minutes")
    private Integer lightMinutes;

    @Column(name = "deep_minutes")
    private Integer deepMinutes;

    @Column(name = "rem_minutes")
    private Integer remMinutes;

    @Column(name = "bed_time", nullable = false)
    private Instant bedTime;

    @Column(name = "wake_time", nullable = false)
    private Instant wakeTime;

    @Column(nullable = false)
    private int score;

    @Column(nullable = false)
    private String source;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
