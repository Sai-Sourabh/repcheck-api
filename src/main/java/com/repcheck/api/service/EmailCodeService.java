package com.repcheck.api.service;

import com.repcheck.api.exception.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Six-digit codes that prove someone can read an inbox. Only a keyed hash of each code is stored. */
@Service
public class EmailCodeService {

    public enum Purpose { SIGNUP, RESET }

    /** A code to email. id lets it be taken back when the email could not be sent. */
    public record Issued(UUID id, String code) {
    }

    private record Live(UUID id, String hash) {
    }

    static final Duration LIFETIME = Duration.ofMinutes(15);
    static final Duration BETWEEN_SENDS = Duration.ofSeconds(60);
    static final int MAX_ATTEMPTS = 5;
    static final int MAX_PER_EMAIL_A_DAY = 10;
    /** Brevo's free plan stops at 300 emails a day. */
    static final int MAX_A_DAY = 280;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public EmailCodeService(JdbcTemplate jdbc, Clock clock, @Value("${app.jwt.secret}") String secret) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /** A new code. Any earlier one for the same email and purpose stops working. */
    public Issued issue(String email, Purpose purpose) {
        Instant now = clock.instant();
        jdbc.update("DELETE FROM email_codes WHERE created_at < ?", at(now.minus(Duration.ofDays(2))));
        if (count("email = ? AND purpose = ? AND created_at > ?", email, purpose.name(), at(now.minus(BETWEEN_SENDS))) > 0) {
            throw tooMany("Wait a minute before asking for another code.");
        }
        Timestamp dayAgo = at(now.minus(Duration.ofDays(1)));
        if (count("email = ? AND created_at > ?", email, dayAgo) >= MAX_PER_EMAIL_A_DAY) {
            throw tooMany("Too many codes for this email today. Try again tomorrow.");
        }
        if (count("created_at > ?", dayAgo) >= MAX_A_DAY) {
            throw tooMany("RepCheck has sent all its emails for today. Try again tomorrow.");
        }
        jdbc.update("UPDATE email_codes SET used_at = ? WHERE email = ? AND purpose = ? AND used_at IS NULL",
                at(now), email, purpose.name());
        String code = "%06d".formatted(random.nextInt(1_000_000));
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO email_codes (id, email, purpose, code_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?)",
                id, email, purpose.name(), hash(email, purpose, code), at(now), at(now.plus(LIFETIME)));
        return new Issued(id, code);
    }

    /** Takes back a code whose email was never sent, so the next try doesn't have to wait. */
    public void takeBack(Issued issued) {
        jdbc.update("DELETE FROM email_codes WHERE id = ?", issued.id());
    }

    /**
     * Uses up the code, or throws. Callers in a transaction must keep it on ApiException (noRollbackFor),
     * or wrong tries would not be counted.
     */
    public void use(String email, Purpose purpose, String code) {
        Instant now = clock.instant();
        List<Live> live = jdbc.query("""
                SELECT id, code_hash FROM email_codes
                WHERE email = ? AND purpose = ? AND used_at IS NULL AND expires_at > ?
                ORDER BY created_at DESC LIMIT 1
                """, (rs, i) -> new Live(rs.getObject("id", UUID.class), rs.getString("code_hash")),
                email, purpose.name(), at(now));
        if (live.isEmpty()) {
            throw ApiException.badRequest("That code has expired. Ask for a new one.");
        }
        Live latest = live.get(0);
        // Counted before it is checked, in one statement, so tries sent at the same moment all count.
        if (jdbc.update("UPDATE email_codes SET attempts = attempts + 1 WHERE id = ? AND attempts < ?",
                latest.id(), MAX_ATTEMPTS) == 0) {
            throw ApiException.badRequest("Too many wrong tries. Ask for a new code.");
        }
        if (!MessageDigest.isEqual(latest.hash().getBytes(StandardCharsets.UTF_8),
                hash(email, purpose, code).getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.badRequest("That code is not right. Check the email and try again.");
        }
        if (jdbc.update("UPDATE email_codes SET used_at = ? WHERE id = ? AND used_at IS NULL", at(now), latest.id()) == 0) {
            throw ApiException.badRequest("That code was already used. Ask for a new one.");
        }
    }

    private long count(String where, Object... args) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM email_codes WHERE " + where, Long.class, args);
        return n == null ? 0 : n;
    }

    private String hash(String email, Purpose purpose, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal((email + "|" + purpose + "|" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Timestamp at(Instant instant) {
        return Timestamp.from(instant);
    }

    private static ApiException tooMany(String message) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, message);
    }
}
