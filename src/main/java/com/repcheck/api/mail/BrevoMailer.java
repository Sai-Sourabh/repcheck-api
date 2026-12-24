package com.repcheck.api.mail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Brevo's web API. Render's free plan blocks the usual email (SMTP) ports, so this goes over HTTPS. */
@Component
public class BrevoMailer implements Mailer {

    private static final URI ENDPOINT = URI.create("https://api.brevo.com/v3/smtp/email");

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json;
    private final String key;
    private final String from;

    public BrevoMailer(ObjectMapper json, @Value("${app.mail.brevo-key:}") String key,
                       @Value("${app.mail.from:}") String from) {
        this.json = json;
        this.key = key == null ? "" : key.trim();
        this.from = from == null ? "" : from.trim();
    }

    @Override
    public boolean enabled() {
        return !key.isEmpty() && !from.isEmpty();
    }

    @Override
    public void send(String to, String subject, String text, String html) {
        try {
            HttpRequest request = HttpRequest.newBuilder(ENDPOINT).timeout(Duration.ofSeconds(10))
                    .header("api-key", key).header("Content-Type", "application/json").header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body(to, subject, text, html))).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                String reason = response.body() == null ? "" : response.body();
                String what = "Brevo answered " + response.statusCode() + ": "
                        + reason.substring(0, Math.min(300, reason.length()));
                throw refusesEverything(response.statusCode()) ? new MailDownException(what) : new IllegalStateException(what);
            }
        } catch (IOException e) {
            throw new MailDownException("Brevo could not be reached: " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending an email", e);
        }
    }

    /**
     * Broken on their side (5xx), or our key or address is refused (401, 403). Not 400, a bad email, nor 402 and 429,
     * a used-up allowance: a stranger could cause those.
     */
    static boolean refusesEverything(int status) {
        return status >= 500 || status == 401 || status == 403;
    }

    String body(String to, String subject, String text, String html) throws JsonProcessingException {
        return json.writeValueAsString(Map.of(
                "sender", Map.of("name", "RepCheck", "email", from),
                "to", List.of(Map.of("email", to)),
                "subject", subject, "textContent", text, "htmlContent", html));
    }
}
