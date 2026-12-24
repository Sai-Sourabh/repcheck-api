package com.repcheck.api.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.repcheck.api.mail.MailDownException;
import com.repcheck.api.mail.Mailer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Sign-up and password reset with codes, against a real PostgreSQL and a pretend inbox. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "REPCHECK_IT", matches = "true")
class EmailCodeIntegrationTest {

    record Mail(String to, String subject, String text) {
    }

    static class Inbox implements Mailer {
        final List<Mail> mails = new CopyOnWriteArrayList<>();
        /** One address the mail service won't take. */
        volatile boolean refused;
        /** The whole mail service is out. */
        volatile boolean down;

        @Override
        public boolean enabled() {
            return true;
        }

        @Override
        public void send(String to, String subject, String text, String html) {
            if (refused) {
                throw new IllegalStateException("bad address");
            }
            if (down) {
                throw new MailDownException("no network");
            }
            assertThat(html).contains(subject.substring(0, 6));
            mails.add(new Mail(to, subject, text));
        }

        String code() {
            return mails.get(mails.size() - 1).subject().substring(0, 6);
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        Inbox inbox() {
            return new Inbox();
        }
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Inbox inbox;

    private String email;

    @BeforeEach
    void freshInbox() {
        email = "code-" + UUID.randomUUID() + "@repcheck.test";
        inbox.mails.clear();
        inbox.refused = false;
        inbox.down = false;
        jdbc.update("DELETE FROM email_codes");
    }

    private JsonNode send(MockHttpServletRequestBuilder request, Object body, int status) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        MvcResult result = mvc.perform(request).andReturn();
        String text = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as(text).isEqualTo(status);
        return text.isEmpty() ? null : json.readTree(text);
    }

    private Map<String, String> person(String password, String name) {
        return Map.of("email", email, "password", password, "displayName", name);
    }

    private Map<String, String> confirm(String password, String name, String code) {
        return Map.of("email", email, "password", password, "displayName", name, "code", code);
    }

    private static String wrong(String code) {
        return "%06d".formatted((Integer.parseInt(code) + 1) % 1_000_000);
    }

    /** Lets a minute pass for the wait between two codes. */
    private void aMinuteLater() {
        jdbc.update("UPDATE email_codes SET created_at = created_at - interval '61 seconds'");
    }

    private String signUp(String password) throws Exception {
        send(post("/api/auth/signup"), person(password, "Owner"), 202);
        return send(post("/api/auth/signup/confirm"), confirm(password, "Owner", inbox.code()), 201).get("token").asText();
    }

    private int me(String token) throws Exception {
        return mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
    }

    private long accounts() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, email);
        return n == null ? 0 : n;
    }

    @Test
    void noAccountUntilTheCodeIsEntered() throws Exception {
        assertThat(send(get("/api/auth/options"), null, 200).get("emailCodes").asBoolean()).isTrue();
        JsonNode asked = send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        assertThat(asked.get("codeSent").asBoolean()).isTrue();
        assertThat(asked.get("session").isNull()).isTrue();
        assertThat(inbox.mails).hasSize(1);
        assertThat(inbox.mails.get(0).to()).isEqualTo(email);
        assertThat(accounts()).isZero();
        send(post("/api/auth/login"), Map.of("email", email, "password", "password123"), 401);

        send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", wrong(inbox.code())), 400);
        assertThat(accounts()).isZero();
        // Capital letters and spaces are the same inbox.
        JsonNode auth = send(post("/api/auth/signup/confirm"), Map.of("email", email.toUpperCase(), "password", "password123",
                "displayName", "Owner", "gender", "MALE", "code", inbox.code()), 201);
        assertThat(auth.get("user").get("email").asText()).isEqualTo(email);
        assertThat(me(auth.get("token").asText())).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();

        // The code is spent, the email is taken, and the way in without a code is closed.
        send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", inbox.code()), 400);
        send(post("/api/auth/signup"), person("password123", "Again"), 409);
        send(post("/api/auth/register"), Map.of("email", "x" + email, "password", "password123", "displayName", "Old app"), 400);
    }

    @Test
    void askingWithSomeoneElsesEmailGivesNothingAway() throws Exception {
        // A stranger asks first. The owner gets the code and signs up with their own password.
        send(post("/api/auth/signup"), person("strangers-pass", "Stranger"), 202);
        send(post("/api/auth/signup/confirm"), confirm("owners-pass", "Owner", inbox.code()), 201);
        send(post("/api/auth/login"), Map.of("email", email, "password", "strangers-pass"), 401);
        send(post("/api/auth/login"), Map.of("email", email, "password", "owners-pass"), 200);
    }

    @Test
    void guessingStopsAfterFiveTries() throws Exception {
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        String code = inbox.code();
        for (int i = 0; i < 5; i++) {
            send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", wrong(code)), 400);
        }
        // Even the right one no longer works.
        assertThat(send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", code), 400)
                .get("message").asText()).contains("Too many wrong tries");
        assertThat(accounts()).isZero();
        aMinuteLater();
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", inbox.code()), 201);
    }

    @Test
    void codesExpireAndAreLimited() throws Exception {
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        send(post("/api/auth/signup"), person("password123", "Owner"), 429);
        aMinuteLater();
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        jdbc.update("UPDATE email_codes SET expires_at = now() - interval '1 second'");
        assertThat(send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", inbox.code()), 400)
                .get("message").asText()).contains("expired");
        for (int i = 2; i < 10; i++) {
            aMinuteLater();
            send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        }
        aMinuteLater();
        assertThat(send(post("/api/auth/signup"), person("password123", "Owner"), 429).get("message").asText()).contains("today");
        send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", "12ab"), 400);
    }

    @Test
    void aLateEmailStillWorksAfterAskingAgain() throws Exception {
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        String late = inbox.code();
        aMinuteLater();
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        String newest = inbox.code();
        send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", late), 201);
        // Using one spends the others.
        assertThat(send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", newest), 400)
                .get("message").asText()).contains("expired");
    }

    @Test
    void severalCodesDoNotGiveAGuesserMoreTries() throws Exception {
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        String first = inbox.code();
        aMinuteLater();
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        String second = inbox.code();
        String guess = wrong(first).equals(second) ? wrong(second) : wrong(first);
        for (int i = 0; i < 5; i++) {
            send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", guess), 400);
        }
        for (String code : List.of(first, second)) {
            assertThat(send(post("/api/auth/signup/confirm"), confirm("password123", "Owner", code), 400)
                    .get("message").asText()).contains("Too many wrong tries");
        }
        assertThat(accounts()).isZero();
    }

    @Test
    void anAddressTheMailServiceRefusesDoesNotGetIn() throws Exception {
        inbox.refused = true;
        send(post("/api/auth/signup"), person("password123", "Owner"), 424);
        assertThat(accounts()).isZero();
        inbox.refused = false;
        // Nothing was sent, so there is no minute to wait.
        send(post("/api/auth/signup"), person("password123", "Owner"), 202);
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token);
    }

    @Test
    void whenEmailsAreDownPeopleGetInAndConfirmLater() throws Exception {
        inbox.down = true;
        JsonNode answer = send(post("/api/auth/signup"), person("password123", "Owner"), 202);
        assertThat(answer.get("codeSent").asBoolean()).isFalse();
        assertThat(answer.at("/session/user/confirmEmail").asBoolean()).isTrue();
        String token = answer.at("/session/token").asText();
        assertThat(send(as(token, get("/api/users/me")), null, 200).get("confirmEmail").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();

        // Still down: nothing to enter yet, and no minute to wait afterwards.
        send(as(token, post("/api/users/me/email/code")), Map.of("email", email), 424);
        inbox.down = false;
        send(as(token, post("/api/users/me/email/code")), Map.of("email", email), 202);
        send(as(token, post("/api/users/me/email/confirm")), Map.of("email", email, "code", wrong(inbox.code())), 400);
        assertThat(send(as(token, post("/api/users/me/email/confirm")), Map.of("email", email.toUpperCase(), "code", inbox.code()), 200)
                .get("confirmEmail").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();
        send(as(token, post("/api/users/me/email/code")), Map.of("email", email), 400);
        send(post("/api/users/me/email/code"), Map.of("email", email), 401);
    }

    @Test
    void aMistypedEmailCanBeCorrectedWhileConfirming() throws Exception {
        signUp("password123");
        String taken = email;
        String right = "right-" + taken;
        email = "typo-" + taken;
        inbox.down = true;
        String token = send(post("/api/auth/signup"), person("password123", "Owner"), 202).at("/session/token").asText();
        inbox.down = false;

        send(as(token, post("/api/users/me/email/code")), Map.of("email", taken), 409);
        send(as(token, post("/api/users/me/email/code")), Map.of("email", right), 202);
        assertThat(inbox.mails.get(inbox.mails.size() - 1).to()).isEqualTo(right);
        // The code belongs to the address it was sent to.
        send(as(token, post("/api/users/me/email/confirm")), Map.of("email", email, "code", inbox.code()), 400);
        assertThat(send(as(token, post("/api/users/me/email/confirm")), Map.of("email", right, "code", inbox.code()), 200)
                .get("email").asText()).isEqualTo(right);
        send(post("/api/auth/login"), Map.of("email", right, "password", "password123"), 200);
        assertThat(accounts()).isZero();
    }

    @Test
    void theOwnerCanTakeBackAnEmailUsedWhileEmailsWereDown() throws Exception {
        inbox.down = true;
        String stranger = send(post("/api/auth/signup"), person("strangers-pass", "Stranger"), 202).at("/session/token").asText();
        send(post("/api/auth/password/forgot"), Map.of("email", email), 424);
        inbox.down = false;
        Thread.sleep(1100);
        send(post("/api/auth/password/forgot"), Map.of("email", email), 202);
        assertThat(send(post("/api/auth/password/reset"), Map.of("email", email, "code", inbox.code(), "password", "owners-pass"), 200)
                .at("/user/confirmEmail").asBoolean()).isFalse();
        assertThat(me(stranger)).isEqualTo(401);
    }

    @Test
    void askingAgainWithoutAPasswordNeverMakesAnAccount() throws Exception {
        // The app was closed on the code screen: it no longer knows the password, so it sends a stand-in.
        inbox.down = true;
        send(post("/api/auth/signup"), person("not-used-yet", "Owner"), 424);
        assertThat(accounts()).isZero();
    }

    @Test
    void resettingThePasswordSignsOutEveryOtherDevice() throws Exception {
        String oldPhone = signUp("password123");
        assertThat(me(oldPhone)).isEqualTo(200);
        String signupCode = inbox.code();
        // Tokens carry whole seconds: make sure the old one is from an earlier second.
        Thread.sleep(1100);

        send(post("/api/auth/password/forgot"), Map.of("email", email.toUpperCase()), 202);
        assertThat(inbox.mails).hasSize(2);
        String code = inbox.code();
        // A sign-up code is not a reset code.
        if (!signupCode.equals(code)) {
            send(post("/api/auth/password/reset"), Map.of("email", email, "code", signupCode, "password", "new-password"), 400);
        }
        send(post("/api/auth/password/reset"), Map.of("email", email, "code", code, "password", "short"), 400);
        JsonNode auth = send(post("/api/auth/password/reset"), Map.of("email", email, "code", code, "password", "new-password"), 200);

        assertThat(me(auth.get("token").asText())).isEqualTo(200);
        assertThat(me(oldPhone)).isEqualTo(401);
        send(post("/api/auth/login"), Map.of("email", email, "password", "password123"), 401);
        assertThat(me(send(post("/api/auth/login"), Map.of("email", email, "password", "new-password"), 200)
                .get("token").asText())).isEqualTo(200);
        send(post("/api/auth/password/reset"), Map.of("email", email, "code", code, "password", "another-pass"), 400);
    }

    @Test
    void theRealOwnerCanTakeBackAnEmailSomeoneElseUsed() throws Exception {
        // An account from before codes existed, made by a stranger.
        String stranger = signUp("strangers-pass");
        jdbc.update("UPDATE users SET email_verified_at = NULL WHERE email = ?", email);
        Thread.sleep(1100);
        send(post("/api/auth/password/forgot"), Map.of("email", email), 202);
        send(post("/api/auth/password/reset"), Map.of("email", email, "code", inbox.code(), "password", "owners-pass"), 200);
        assertThat(me(stranger)).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();
    }

    @Test
    void forgottenPasswordNeverSaysWhetherTheAccountExists() throws Exception {
        send(post("/api/auth/password/forgot"), Map.of("email", email), 202);
        assertThat(inbox.mails).isEmpty();
    }

    @Test
    void oneVisitorCannotUseUpTheEmails() throws Exception {
        List<Integer> answers = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            answers.add(mvc.perform(post("/api/auth/password/forgot").header("CF-Connecting-IP", "203.0.113.7")
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email))))
                    .andReturn().getResponse().getStatus());
        }
        assertThat(answers.subList(0, 20)).containsOnly(202);
        assertThat(answers.get(20)).isEqualTo(429);
    }

    private MockHttpServletRequestBuilder loginFrom(String address) {
        return post("/api/auth/login").header("CF-Connecting-IP", address);
    }

    @Test
    void tooManyWrongPasswordsLockTheGuesserButNotTheOwner() throws Exception {
        signUp("password123");
        Map<String, String> wrong = Map.of("email", email, "password", "a-guess");
        Map<String, String> right = Map.of("email", email, "password", "password123");
        for (int i = 0; i < 10; i++) {
            send(loginFrom("198.51.100.7"), wrong, 401);
        }
        assertThat(send(loginFrom("198.51.100.7"), right, 429).get("message").asText())
                .contains("Too many wrong passwords").contains("reset your password");
        send(loginFrom("203.0.113.5"), right, 200);

        aMinuteLater();
        send(post("/api/auth/password/forgot"), Map.of("email", email), 202);
        send(post("/api/auth/password/reset"), Map.of("email", email, "code", inbox.code(), "password", "new-password"), 200);
        send(loginFrom("198.51.100.7"), Map.of("email", email, "password", "new-password"), 200);
    }
}
