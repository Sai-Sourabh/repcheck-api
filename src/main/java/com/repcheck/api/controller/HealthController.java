package com.repcheck.api.controller;

import com.repcheck.api.dto.HealthDtos.SleepNightResponse;
import com.repcheck.api.dto.HealthDtos.SyncKeyResponse;
import com.repcheck.api.dto.HealthDtos.SyncRequest;
import com.repcheck.api.dto.HealthDtos.SyncResponse;
import com.repcheck.api.dto.HealthDtos.SyncStatusResponse;
import com.repcheck.api.security.AuthUser;
import com.repcheck.api.service.HealthSyncService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Watch sync: steps and sleep")
public class HealthController {

    private final HealthSyncService health;

    public HealthController(HealthSyncService health) {
        this.health = health;
    }

    /** Accepts a login token, or an X-Sync-Key header (the only endpoint a sync key opens). */
    @PostMapping("/sync/health")
    public SyncResponse sync(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody SyncRequest request) {
        return health.sync(user.id(), request);
    }

    @GetMapping("/sleep")
    public List<SleepNightResponse> sleep(@AuthenticationPrincipal AuthUser user,
                                          @RequestParam(defaultValue = "371") int days) {
        return health.sleep(user.id(), days);
    }

    @GetMapping("/sync/status")
    public SyncStatusResponse status(@AuthenticationPrincipal AuthUser user) {
        return health.status(user.id());
    }

    @PostMapping("/sync/key")
    @ResponseStatus(HttpStatus.CREATED)
    public SyncKeyResponse createKey(@AuthenticationPrincipal AuthUser user) {
        return health.createKey(user.id());
    }

    @DeleteMapping("/sync/key")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteKey(@AuthenticationPrincipal AuthUser user) {
        health.deleteKey(user.id());
    }
}
