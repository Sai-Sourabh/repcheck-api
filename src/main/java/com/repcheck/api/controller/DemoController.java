package com.repcheck.api.controller;

import com.repcheck.api.dto.DemoDtos.DemoVisitRequest;
import com.repcheck.api.service.DemoVisitService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/demo")
@Tag(name = "Demo: who opened it")
public class DemoController {

    private final DemoVisitService visits;

    public DemoController(DemoVisitService visits) {
        this.visits = visits;
    }

    @PostMapping("/visits")
    public ResponseEntity<Void> visit(@Valid @RequestBody DemoVisitRequest request, HttpServletRequest http) {
        String forwarded = http.getHeader("X-Forwarded-For");
        String address = forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].strip() : http.getRemoteAddr();
        return visits.record(request.name(), address) ? ResponseEntity.noContent().build() : ResponseEntity.status(429).build();
    }
}
