package com.repcheck.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class AuthDtos {

    static final String GENDERS = "MALE|FEMALE|NON_BINARY";
    static final String CODE = "\\d{6}";

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 100) String displayName,
            @Pattern(regexp = GENDERS) String gender) {
    }

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {
    }

    /** emailCodes: whether this server can send codes, so sign-up asks for one and passwords can be reset. */
    public record AuthOptionsResponse(boolean emailCodes) {
    }

    /** codeSent: enter the code to finish. Otherwise the account already exists and session signs it in. */
    public record SignupResponse(boolean codeSent, AuthResponse session) {
    }

    public record ConfirmSignupRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 100) String displayName,
            @Pattern(regexp = GENDERS) String gender,
            @NotBlank @Pattern(regexp = CODE, message = "The code is 6 digits") String code) {
    }

    /** email may differ from the account's: nobody could spot a typing mistake while emails were down. */
    public record EmailCodeRequest(@NotBlank @Email @Size(max = 255) String email) {
    }

    public record ConfirmEmailRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Pattern(regexp = CODE, message = "The code is 6 digits") String code) {
    }

    public record ForgotPasswordRequest(@NotBlank @Email String email) {
    }

    public record ResetPasswordRequest(
            @NotBlank @Email String email,
            @NotBlank @Pattern(regexp = CODE, message = "The code is 6 digits") String code,
            @NotBlank @Size(min = 8, max = 72) String password) {
    }

    /** confirmEmail: signed up while emails were down, so the email still has to be confirmed with a code. */
    public record UserResponse(UUID id, String email, String displayName, Double bodyWeightKg,
                               int weeklyStepsGoal, int weeklyWorkoutGoal, String gender, boolean confirmEmail) {
    }

    public record AuthResponse(String token, UserResponse user) {
    }

    public record UpdateProfileRequest(
            @Size(min = 1, max = 100) String displayName,
            @Min(1000) @Max(500000) Integer weeklyStepsGoal,
            @Min(1) @Max(14) Integer weeklyWorkoutGoal,
            @Pattern(regexp = GENDERS) String gender) {
    }
}
