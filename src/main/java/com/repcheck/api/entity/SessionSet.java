package com.repcheck.api.entity;

import com.repcheck.api.domain.SetVariant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "session_sets")
@Getter
@Setter
@NoArgsConstructor
public class SessionSet {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "exercise_id", nullable = false)
    private UUID exerciseId;

    /** Order of the set within the whole session. */
    @Column(name = "seq", nullable = false)
    private int sequence;

    /** Order of the set within its exercise. */
    @Column(name = "set_number", nullable = false)
    private int setNumber;

    @Column(name = "weight_kg", nullable = false)
    private double weightKg;

    @Column(nullable = false)
    private int reps;

    /** Reps done with good form. Null means all of them. */
    @Column(name = "clean_reps")
    private Integer cleanReps;

    @Column(name = "estimated_1rm", nullable = false)
    private double estimatedOneRm;

    @Column(name = "rest_seconds")
    private Integer restSeconds;

    /** Seconds held per rep, or for the whole set when reps is 1 (plank). Null when not tracked. */
    @Column(name = "hold_seconds")
    private Integer holdSeconds;

    /** Cable attachment and width, such as MAG_CLOSE. Null when not logged. */
    private String grip;

    /** One side at a time: weight and reps are per side. */
    @Column(nullable = false)
    private boolean unilateral;

    /** Times the weight was moved per rep, for volume. See SetVariant.sides. */
    @Column(nullable = false)
    private int sides = 1;

    public SetVariant variant() {
        return new SetVariant(grip, unilateral);
    }
}
