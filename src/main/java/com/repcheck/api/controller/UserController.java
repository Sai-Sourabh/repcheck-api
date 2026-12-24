package com.repcheck.api.controller;

import com.repcheck.api.dto.AuthDtos.ConfirmEmailRequest;
import com.repcheck.api.dto.AuthDtos.EmailCodeRequest;
import com.repcheck.api.dto.AuthDtos.UpdateProfileRequest;
import com.repcheck.api.dto.AuthDtos.UserResponse;
import com.repcheck.api.security.AuthUser;
import com.repcheck.api.security.SendLimiter;
import com.repcheck.api.service.UserService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "User")
public class UserController {

    private final UserService userService;
    private final SendLimiter limiter;

    public UserController(UserService userService, SendLimiter limiter) {
        this.userService = userService;
        this.limiter = limiter;
    }

    @GetMapping("/health")
    @SecurityRequirements
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @GetMapping("/users/me")
    public UserResponse me(@AuthenticationPrincipal AuthUser user) {
        return userService.me(user.id());
    }

    @PatchMapping("/users/me")
    public UserResponse update(@AuthenticationPrincipal AuthUser user,
                               @Valid @RequestBody UpdateProfileRequest request) {
        return userService.update(user.id(), request);
    }

    /** Emails a code to an account that was let in while emails were down. */
    @PostMapping("/users/me/email/code")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void sendEmailCode(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody EmailCodeRequest request,
                              @RequestHeader(name = AuthController.ADDRESS, required = false) String address) {
        limiter.check(address);
        userService.sendConfirmCode(user.id(), request.email());
    }

    @PostMapping("/users/me/email/confirm")
    public UserResponse confirmEmail(@AuthenticationPrincipal AuthUser user,
                                     @Valid @RequestBody ConfirmEmailRequest request) {
        return userService.confirmEmail(user.id(), request.email(), request.code());
    }
}
