package com.repcheck.api.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private final SecretKey key;
    private final long expirationMs;

    public JwtService(@Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.expiration-ms}") long expirationMs) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("app.jwt.secret must be at least 32 characters");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.expirationMs = expirationMs;
    }

    public String generate(UUID userId, String email) {
        Date now = new Date();
        return Jwts.builder()
                .subject(userId.toString())
                .claim("email", email)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expirationMs))
                .signWith(key)
                .compact();
    }

    private static final long ADMIN_EXPIRATION_MS = 12L * 60 * 60 * 1000;

    /** Admin tokens have subject "admin", so they never parse as a user token (subject must be a UUID). */
    public String generateAdmin() {
        Date now = new Date();
        return Jwts.builder()
                .subject("admin")
                .claim("role", "admin")
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ADMIN_EXPIRATION_MS))
                .signWith(key)
                .compact();
    }

    public boolean isAdmin(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            return "admin".equals(claims.getSubject()) && "admin".equals(claims.get("role", String.class));
        } catch (JwtException | IllegalArgumentException ex) {
            return false;
        }
    }

    /** Who a token belongs to and when it was handed out. */
    public record Session(AuthUser user, Instant issuedAt) {
    }

    /** Empty when the token is missing, malformed, tampered with or expired. */
    public Optional<Session> parse(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            AuthUser user = new AuthUser(UUID.fromString(claims.getSubject()), claims.get("email", String.class));
            return Optional.of(new Session(user, claims.getIssuedAt() == null ? null : claims.getIssuedAt().toInstant()));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
