package com.repcheck.api.controller;

import com.repcheck.api.dto.AdminDtos.AdminLoginRequest;
import com.repcheck.api.dto.AdminDtos.AdminLoginResponse;
import com.repcheck.api.dto.AdminDtos.AdminStatsResponse;
import com.repcheck.api.dto.AdminDtos.ServerLoadResponse;
import com.repcheck.api.service.AdminService;
import com.repcheck.api.service.ServerLoadService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin: sign-ups and usage")
public class AdminController {

    private final AdminService admin;
    private final ServerLoadService load;

    public AdminController(AdminService admin, ServerLoadService load) {
        this.admin = admin;
        this.load = load;
    }

    @PostMapping("/login")
    public AdminLoginResponse login(@Valid @RequestBody AdminLoginRequest request) {
        return new AdminLoginResponse(admin.login(request.username(), request.password()));
    }

    @GetMapping("/stats")
    public AdminStatsResponse stats(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        admin.requireAdmin(authorization);
        return admin.stats();
    }

    @GetMapping("/load")
    public ServerLoadResponse load(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        admin.requireAdmin(authorization);
        return load.now();
    }
}
