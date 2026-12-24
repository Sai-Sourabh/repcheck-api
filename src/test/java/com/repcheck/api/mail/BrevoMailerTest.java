package com.repcheck.api.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class BrevoMailerTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void needsBothAKeyAndASender() {
        assertThat(new BrevoMailer(json, "", "").enabled()).isFalse();
        assertThat(new BrevoMailer(json, "key", " ").enabled()).isFalse();
        assertThat(new BrevoMailer(json, null, "me@example.com").enabled()).isFalse();
        assertThat(new BrevoMailer(json, "key", "me@example.com").enabled()).isTrue();
    }

    @Test
    void writesWhatBrevoExpects() throws Exception {
        CodeEmail mail = CodeEmail.forSignup("012345");
        JsonNode body = json.readTree(new BrevoMailer(json, "key", "me@example.com")
                .body("you@example.com", mail.subject(), mail.text(), mail.html()));
        assertThat(body.at("/sender/email").asText()).isEqualTo("me@example.com");
        assertThat(body.at("/to/0/email").asText()).isEqualTo("you@example.com");
        assertThat(body.get("subject").asText()).isEqualTo("012345 is your RepCheck code");
        assertThat(body.get("textContent").asText()).contains("012345");
        assertThat(body.get("htmlContent").asText()).contains("012345").doesNotContain("%s");
        assertThat(body.toString()).doesNotContain("\"key\"");
    }

    @Test
    void onlyAnOutageCountsAsDown() {
        for (int status : new int[] {401, 403, 500, 502, 503, 522}) {
            assertThat(BrevoMailer.refusesEverything(status)).as("%d", status).isTrue();
        }
        for (int status : new int[] {400, 402, 404, 429}) {
            assertThat(BrevoMailer.refusesEverything(status)).as("%d", status).isFalse();
        }
    }
}
