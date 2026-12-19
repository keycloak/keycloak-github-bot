package org.keycloak.gh.bot.security.sla;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;

@ApplicationScoped
class KevCatalog {
    // Download the public catalog without sending any private issue data or installation credentials.
    private static final URI CATALOG = URI.create(
            "https://api.github.com/repos/cisagov/kev-data/contents/known_exploited_vulnerabilities.json");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    Optional<LocalDate> dateAdded(String cve) throws IOException {
        var request = HttpRequest.newBuilder(CATALOG).timeout(Duration.ofSeconds(20))
                .header("Accept", "application/vnd.github.raw+json").build();
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException("KEV catalog returned HTTP " + response.statusCode());
            }
            return findDate(response.body(), cve);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    static Optional<LocalDate> findDate(byte[] json, String cve) throws IOException {
        var entries = new ObjectMapper().readTree(json).path("vulnerabilities");
        if (!entries.isArray()) {
            throw new IOException("Invalid KEV catalog");
        }
        for (var entry : entries) {
            if (cve.equals(entry.path("cveID").asText())) {
                return Optional.ofNullable(entry.path("dateAdded").textValue())
                        .filter(date -> !date.isBlank()).map(LocalDate::parse);
            }
        }
        return Optional.empty();
    }
}
