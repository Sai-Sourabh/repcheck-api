package com.repcheck.api.entity;

import com.repcheck.api.domain.SetVariant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "exercise_history")
@Getter
@Setter
@NoArgsConstructor
public class ExerciseHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "exercise_id", nullable = false)
    private UUID exerciseId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "session_date", nullable = false)
    private LocalDate sessionDate;

    @Column(name = "best_1rm", nullable = false)
    private double bestOneRm;

    @Column(name = "best_weight_kg", nullable = false)
    private double bestWeightKg;

    @Column(name = "best_reps", nullable = false)
    private int bestReps;

    @Column(name = "total_volume_kg", nullable = false)
    private double totalVolumeKg;

    @Column(name = "total_sets", nullable = false)
    private int totalSets;

    @Column(name = "total_reps", nullable = false)
    private int totalReps;

    /** Reps done with good form, summed over the session's sets. */
    @Column(name = "clean_reps", nullable = false)
    private int cleanReps;

    /** Heaviest weight used in the session, whatever the form. */
    @Column(name = "top_weight_kg", nullable = false)
    private double topWeightKg;

    /** Null for the first ever session of an exercise. */
    @Column(name = "delta_pct")
    private Double deltaPct;

    /** UP (new best), HOLD (none for longer than usual), DOWN (down twice in a row), SAME or NEW. */
    @Column(name = "delta_direction", nullable = false)
    private String deltaDirection;

    /** 0 on a new best, null on the first log and just after a break. */
    @Column(name = "sessions_since_best")
    private Integer sessionsSinceBest;

    @Column(name = "is_pr", nullable = false)
    private boolean pr;

    /** The rules this row was judged with, see HistoryService.RULES_VERSION. */
    @Column(name = "rules_version", nullable = false)
    private int rulesVersion;

    /** The judged top set: heaviest weight with clean reps. Null for bodyweight. */
    @Column(name = "top_set_weight_kg")
    private Double topSetWeightKg;

    @Column(name = "top_set_reps")
    private Integer topSetReps;

    /** Rows are per variant: one per exercise, grip and side mode in a session. */
    private String grip;

    @Column(nullable = false)
    private boolean unilateral;

    public SetVariant variant() {
        return new SetVariant(grip, unilateral);
    }
}
