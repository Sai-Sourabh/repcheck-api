package com.repcheck.api.security;

import com.repcheck.api.service.HealthSyncService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets a sync client (an iPhone Shortcut) post watch data with a personal key instead of a
 * login. The key opens POST /api/sync/health and nothing else, so a leaked key cannot read data.
 */
@Component
public class SyncKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Sync-Key";
    public static final String PATH = "/api/sync/health";

    private final HealthSyncService health;

    public SyncKeyFilter(HealthSyncService health) {
        this.health = health;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (key != null && "POST".equals(request.getMethod()) && PATH.equals(request.getRequestURI())
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            health.authenticate(key).ifPresent(user -> SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user, null, List.of())));
        }
        chain.doFilter(request, response);
    }
}
