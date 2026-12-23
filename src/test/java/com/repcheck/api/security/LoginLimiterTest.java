package com.repcheck.api.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.repcheck.api.exception.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginLimiterTest {

    private static final String HOME = "203.0.113.5";
    private static final String STRANGER = "198.51.100.7";

    private final MovingClock clock = new MovingClock();
    private final LoginLimiter limiter = new LoginLimiter(clock);

    private void wrong(int times, String email, String address) {
        for (int i = 0; i < times; i++) {
            limiter.begin(email, address);
        }
    }

    private void assertLocked(String email, String address) {
        assertThatThrownBy(() -> limiter.begin(email, address))
                .isInstanceOf(ApiException.class).hasMessageContaining("Too many wrong passwords");
    }

    private void assertOpen(String email, String address) {
        assertThatCode(() -> limiter.begin(email, address)).doesNotThrowAnyException();
    }

    @Test
    void locksAfterTenWrongPasswordsAndOpensAfterFifteenMinutes() {
        wrong(10, "sai@example.com", HOME);
        assertLocked("sai@example.com", HOME);
        assertLocked(" SAI@Example.com ", HOME);
        clock.forward(Duration.ofMinutes(14));
        assertThatThrownBy(() -> limiter.begin("sai@example.com", HOME)).hasMessageContaining("Wait 1 minute and");
        clock.forward(Duration.ofMinutes(1));
        assertOpen("sai@example.com", HOME);
    }

    @Test
    void aStrangersGuessesDontLockTheOwnerOut() {
        wrong(10, "sai@example.com", STRANGER);
        assertLocked("sai@example.com", STRANGER);
        assertOpen("sai@example.com", HOME);
    }

    @Test
    void theRightPasswordForgetsTheSlips() {
        wrong(9, "sai@example.com", HOME);
        limiter.begin("sai@example.com", HOME);
        limiter.succeeded("sai@example.com", HOME);
        wrong(10, "sai@example.com", HOME);
        assertLocked("sai@example.com", HOME);
    }

    @Test
    void loggingInToTheirOwnAccountDoesntBuyAGuesserMoreTries() {
        for (int i = 0; i < 50; i++) {
            limiter.begin("victim" + i + "@example.com", STRANGER);
            if (i < 49) {
                limiter.begin("own@example.com", STRANGER);
                limiter.succeeded("own@example.com", STRANGER);
            }
        }
        assertLocked("another@example.com", STRANGER);
        assertOpen("another@example.com", HOME);
    }

    @Test
    void manyVisitorsOnOneAccountAreStoppedToo() {
        for (int i = 0; i < 100; i++) {
            limiter.begin("sai@example.com", "198.51.100." + i);
        }
        assertLocked("sai@example.com", HOME);
        limiter.passwordChanged("Sai@example.com");
        assertOpen("sai@example.com", HOME);
    }

    @Test
    void aFriendOnTheSameWifiIsNotLocked() {
        wrong(10, "sai@example.com", HOME);
        assertOpen("friend@example.com", HOME);
    }

    @Test
    void aServerFaultIsNotAWrongPassword() {
        for (int i = 0; i < 30; i++) {
            limiter.begin("sai@example.com", HOME);
            limiter.takeBack("sai@example.com", HOME);
        }
        assertOpen("sai@example.com", HOME);
    }

    @Test
    void worksWithoutAnAddress() {
        wrong(10, "sai@example.com", null);
        assertLocked("sai@example.com", null);
        assertOpen("friend@example.com", null);
    }

    private static final class MovingClock extends Clock {
        private Instant now = Instant.parse("2026-12-23T10:00:00Z");

        void forward(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
