package com.repcheck.api.job;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Render's free plan stops an instance after 15 minutes without inbound traffic, and a
 * cold start takes over a minute. While the app is up it calls its own public URL every
 * 9 minutes; that goes through Render's router, so it counts as traffic and the instance
 * stays up. Render sets RENDER_EXTERNAL_URL; locally it is empty and this does nothing.
 */
@Component
public class KeepAwake {

    private static final Logger log = LoggerFactory.getLogger(KeepAwake.class);

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private final String url;

    public KeepAwake(@Value("${RENDER_EXTERNAL_URL:}") String externalUrl) {
        this.url = externalUrl == null || externalUrl.isBlank() ? null : externalUrl.replaceAll("/+$", "") + "/api/health";
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 540_000)
    public void ping() {
        if (url == null) {
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET().build();
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status != 200) {
                log.warn("Keep-awake ping got HTTP {}", status);
            }
        } catch (Exception e) {
            log.warn("Keep-awake ping failed: {}", e.toString());
        }
    }

    String url() {
        return url;
    }
}
