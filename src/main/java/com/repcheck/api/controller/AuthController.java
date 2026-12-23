package com.repcheck.api.controller;

import com.repcheck.api.dto.AuthDtos.AuthOptionsResponse;
import com.repcheck.api.dto.AuthDtos.AuthResponse;
import com.repcheck.api.dto.AuthDtos.ConfirmSignupRequest;
import com.repcheck.api.dto.AuthDtos.ForgotPasswordRequest;
import com.repcheck.api.dto.AuthDtos.LoginRequest;
import com.repcheck.api.dto.AuthDtos.RegisterRequest;
import com.repcheck.api.dto.AuthDtos.ResetPasswordRequest;
import com.repcheck.api.dto.AuthDtos.SignupResponse;
import com.repcheck.api.security.SendLimiter;
import com.repcheck.api.service.UserService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth")
@SecurityRequirements
public class AuthController {

    /** Set by Render's proxy, which overwrites whatever a caller sends. */
    private static final String ADDRESS = "CF-Connecting-IP";

    private final UserService userService;
    private final SendLimiter limiter;

    public AuthController(UserService userService, SendLimiter limiter) {
        this.userService = userService;
        this.limiter = limiter;
    }

    @GetMapping("/options")
    public AuthOptionsResponse options() {
        return new AuthOptionsResponse(userService.emailCodesOn());
    }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SignupResponse signup(@Valid @RequestBody RegisterRequest request,
                                 @RequestHeader(name = ADDRESS, required = false) String address) {
        limiter.check(address);
        return userService.signup(request);
    }

    @PostMapping("/signup/confirm")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse confirmSignup(@Valid @RequestBody ConfirmSignupRequest request) {
        return userService.confirmSignup(request);
    }

    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request,
                               @RequestHeader(name = ADDRESS, required = false) String address) {
        limiter.check(address);
        userService.forgotPassword(request.email());
    }

    @PostMapping("/password/reset")
    public AuthResponse resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        return userService.resetPassword(request);
    }

    /** Sign-up as it was before codes. Kept for phones that still run an older version of the app. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return userService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return userService.login(request);
    }
}
