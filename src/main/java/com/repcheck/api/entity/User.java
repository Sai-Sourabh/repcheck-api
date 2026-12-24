package com.repcheck.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "body_weight_kg")
    private Double bodyWeightKg;

    @Column(name = "weekly_steps_goal", nullable = false)
    private Integer weeklyStepsGoal = 70000;

    @Column(name = "weekly_workout_goal", nullable = false)
    private Integer weeklyWorkoutGoal = 3;

    /** MALE, FEMALE or NON_BINARY. Null until the user has been asked. */
    private String gender;

    /** When a code sent to the email was entered. Null for accounts from before codes existed. */
    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    /** Let in without a code while emails were down. The app asks for one until it has been entered. */
    @Column(name = "email_to_confirm", nullable = false)
    private boolean emailToConfirm;

    /** Sign-ins from before this no longer work. Set by a password reset. */
    @Column(name = "sessions_valid_from")
    private Instant sessionsValidFrom;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
