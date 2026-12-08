package com.repcheck.api.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.repcheck.api.exception.ApiException;
import com.repcheck.api.security.JwtService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AdminLoginTest {

    private final JwtService jwt = new JwtService("test-secret-that-is-at-least-32-characters-long", 3600000);

    private AdminService admin(String user, String pass, Clock clock) {
        return new AdminService(null, jwt, user, pass, ZoneId.of("Asia/Kolkata"), clock);
    }

    @Test
    void offUntilBothAreSet() {
        assertThatThrownBy(() -> admin("", "", Clock.systemUTC()).login("a", "b"))
                .isInstanceOf(ApiException.class).hasMessageContaining("Admin login is off");
    }

    @Test
    void rightLoginGivesAnAdminTokenThatIsNotAUserToken() {
        String token = admin("boss", "secret-pass", Clock.systemUTC()).login("boss", "secret-pass");
        assertThat(jwt.isAdmin(token)).isTrue();
        assertThat(jwt.parse(token)).isEmpty();
    }

    @Test
    void userTokensAreNotAdmin() {
        String user = jwt.generate(java.util.UUID.randomUUID(), "a@b.c");
        assertThat(jwt.isAdmin(user)).isFalse();
        assertThatThrownBy(() -> admin("boss", "x", Clock.systemUTC()).requireAdmin("Bearer " + user))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void locksAfterFiveWrongTries() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC);
        AdminService service = admin("boss", "secret-pass", clock);
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.login("boss", "wrong")).hasMessageContaining("Wrong admin");
        }
        assertThatThrownBy(() -> service.login("boss", "secret-pass")).hasMessageContaining("Too many wrong tries");
    }
}
