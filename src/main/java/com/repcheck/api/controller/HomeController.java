package com.repcheck.api.controller;

import com.repcheck.api.dto.HomeDtos.HomeResponse;
import com.repcheck.api.security.AuthUser;
import com.repcheck.api.service.HomeService;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/home")
@Tag(name = "Home: everything a screen needs in one request")
public class HomeController {

    private final HomeService home;

    public HomeController(HomeService home) {
        this.home = home;
    }

    /** parts: me, templates, recent, lifts, streaks, heatmap, sync, exercises, steps, sleep, previous. */
    @GetMapping
    public HomeResponse home(@AuthenticationPrincipal AuthUser user, @RequestParam Set<String> parts,
                             @RequestParam(required = false) List<UUID> exerciseIds) {
        return home.get(user.id(), parts, exerciseIds);
    }
}
