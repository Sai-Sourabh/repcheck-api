package com.repcheck.api.service;

import com.repcheck.api.dto.AuthDtos.AuthResponse;
import com.repcheck.api.dto.AuthDtos.ConfirmSignupRequest;
import com.repcheck.api.dto.AuthDtos.LoginRequest;
import com.repcheck.api.dto.AuthDtos.RegisterRequest;
import com.repcheck.api.dto.AuthDtos.ResetPasswordRequest;
import com.repcheck.api.dto.AuthDtos.SignupResponse;
import com.repcheck.api.dto.AuthDtos.UpdateProfileRequest;
import com.repcheck.api.dto.AuthDtos.UserResponse;
import com.repcheck.api.entity.User;
import com.repcheck.api.exception.ApiException;
import com.repcheck.api.mail.CodeEmail;
import com.repcheck.api.mail.Mailer;
import com.repcheck.api.repository.UserRepository;
import com.repcheck.api.security.JwtService;
import com.repcheck.api.security.SessionGuard;
import com.repcheck.api.service.EmailCodeService.Issued;
import com.repcheck.api.service.EmailCodeService.Purpose;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final EmailCodeService codes;
    private final Mailer mailer;
    private final SessionGuard sessions;

    public UserService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService,
                       EmailCodeService codes, Mailer mailer, SessionGuard sessions) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.codes = codes;
        this.mailer = mailer;
        this.sessions = sessions;
    }

    public boolean emailCodesOn() {
        return mailer.enabled();
    }

    /** Signs up without a code. Only while this server can't send emails. */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (mailer.enabled()) {
            throw ApiException.badRequest("Signing up has changed. Close RepCheck, open it again and try once more.");
        }
        return create(request.email(), request.password(), request.displayName(), request.gender(), null);
    }

    /** Emails a code and stores nothing else: the account is created by {@link #confirmSignup}. */
    public SignupResponse signup(RegisterRequest request) {
        if (!mailer.enabled()) {
            return new SignupResponse(false,
                    create(request.email(), request.password(), request.displayName(), request.gender(), null));
        }
        String email = normalize(request.email());
        requireFree(email);
        sendCode(email, Purpose.SIGNUP);
        return new SignupResponse(true, null);
    }

    /** The account gets the name and password of whoever has the code, never of whoever asked for it. */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResponse confirmSignup(ConfirmSignupRequest request) {
        codes.use(normalize(request.email()), Purpose.SIGNUP, request.code());
        return create(request.email(), request.password(), request.displayName(), request.gender(), Instant.now());
    }

    /** Says nothing about whether the account exists. */
    public void forgotPassword(String rawEmail) {
        if (!mailer.enabled()) {
            throw new ApiException(HttpStatus.NOT_IMPLEMENTED, "Password reset is not set up yet.");
        }
        String email = normalize(rawEmail);
        if (users.existsByEmailIgnoreCase(email)) {
            sendCode(email, Purpose.RESET);
        }
    }

    /** Sets a new password, signs out every other device and signs this one in. */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResponse resetPassword(ResetPasswordRequest request) {
        String email = normalize(request.email());
        codes.use(email, Purpose.RESET, request.code());
        Optional<User> found = users.findByEmailIgnoreCase(email);
        User user = found.orElseThrow(() -> ApiException.badRequest("That code has expired. Ask for a new one."));
        Instant now = Instant.now();
        // Tokens carry whole seconds, so the one handed out below must not count as older than this.
        Instant from = now.truncatedTo(ChronoUnit.SECONDS);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setSessionsValidFrom(from);
        if (user.getEmailVerifiedAt() == null) {
            user.setEmailVerifiedAt(now);
        }
        user.setUpdatedAt(now);
        users.saveAndFlush(user);
        sessions.endSessionsBefore(user.getId(), from);
        return signedIn(user);
    }

    private AuthResponse create(String rawEmail, String password, String displayName, String gender, Instant verifiedAt) {
        String email = normalize(rawEmail);
        requireFree(email);
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setDisplayName(displayName.trim());
        user.setGender(gender);
        user.setEmailVerifiedAt(verifiedAt);
        users.save(user);
        return signedIn(user);
    }

    private void sendCode(String email, Purpose purpose) {
        Issued issued = codes.issue(email, purpose);
        CodeEmail mail = purpose == Purpose.SIGNUP ? CodeEmail.forSignup(issued.code()) : CodeEmail.forReset(issued.code());
        try {
            mailer.send(email, mail.subject(), mail.text(), mail.html());
        } catch (RuntimeException e) {
            codes.takeBack(issued);
            log.error("Could not send a {} code: {}", purpose, e.getMessage());
            // Not a 5xx: the app reads those as the server starting up and would keep trying.
            throw new ApiException(HttpStatus.FAILED_DEPENDENCY, "The email could not be sent. Try again in a minute.");
        }
    }

    private void requireFree(String email) {
        if (users.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("An account with that email already exists. Log in, or reset the password.");
        }
    }

    private AuthResponse signedIn(User user) {
        return new AuthResponse(jwtService.generate(user.getId(), user.getEmail()), toResponse(user));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = users.findByEmailIgnoreCase(request.email().trim())
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElseThrow(() -> ApiException.unauthorized("Wrong email or password"));
        return signedIn(user);
    }

    @Transactional(readOnly = true)
    public UserResponse me(UUID userId) {
        return toResponse(require(userId));
    }

    @Transactional
    public UserResponse update(UUID userId, UpdateProfileRequest request) {
        User user = require(userId);
        if (request.displayName() != null && !request.displayName().isBlank()) {
            user.setDisplayName(request.displayName().trim());
        }
        if (request.weeklyStepsGoal() != null) {
            user.setWeeklyStepsGoal(request.weeklyStepsGoal());
        }
        if (request.weeklyWorkoutGoal() != null) {
            user.setWeeklyWorkoutGoal(request.weeklyWorkoutGoal());
        }
        if (request.gender() != null) {
            user.setGender(request.gender());
        }
        user.setUpdatedAt(Instant.now());
        return toResponse(user);
    }

    public User require(UUID userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.unauthorized("Account no longer exists"));
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getBodyWeightKg(),
                user.getWeeklyStepsGoal(), user.getWeeklyWorkoutGoal(), user.getGender());
    }
}
