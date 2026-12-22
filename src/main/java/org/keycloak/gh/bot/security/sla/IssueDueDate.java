package org.keycloak.gh.bot.security.sla;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkiverse.githubapp.InstallationTokenProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.kohsuke.github.GHEventPayload;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** The GitHub Java client does not yet expose the issue-field-values endpoints. */
@ApplicationScoped
class IssueDueDate {
    private static final String NAME = "Due date";
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json = new ObjectMapper();

    @Inject
    InstallationTokenProvider tokens;

    @ConfigProperty(name = "quarkus.github-app.rest-api-endpoint", defaultValue = "https://api.github.com")
    String endpoint;

    @FunctionalInterface
    interface Calculation {
        LocalDate calculate() throws IOException;
    }

    LocalDate setIfEmpty(GHEventPayload event, int number, Calculation calculation) throws IOException {
        String repo = event.getRepository().getFullName();
        String path = "/repos/" + repo + "/issues/" + number + "/issue-field-values";
        long installation = event.getInstallation().getId();

        for (var field : request(installation, path + "?per_page=100", null)) {
            if (isDueDate(field, "issue_field_name") && field.hasNonNull("value")) {
                return LocalDate.parse(field.get("value").asText());
            }
        }

        var date = calculation.calculate();
        String org = repo.substring(0, repo.indexOf('/'));
        for (var field : request(installation, "/orgs/" + org + "/issue-fields", null)) {
            if (isDueDate(field, "name") && field.hasNonNull("id")) {
                var value = Map.of("field_id", field.get("id").asLong(), "value", date.toString());
                // POST adds only the supplied value. PUT replaces every field on the issue.
                var updated = request(installation, path, Map.of("issue_field_values", List.of(value)));
                for (var result : updated) {
                    if (isDueDate(result, "issue_field_name") && date.toString().equals(result.path("value").asText())) {
                        return date;
                    }
                }
                throw new IOException("GitHub did not confirm the date update");
            }
        }
        throw new IOException("No accessible Due date field in " + org);
    }

    private boolean isDueDate(JsonNode field, String nameKey) {
        return NAME.equalsIgnoreCase(field.path(nameKey).asText()) && "date".equals(field.path("data_type").asText());
    }

    private JsonNode request(long installation, String path, Object body) throws IOException {
        var builder = HttpRequest.newBuilder(URI.create(endpoint + path)).timeout(Duration.ofSeconds(15))
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer " + tokens.getInstallationToken(installation).token());
        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        }
        try {
            var response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException("GitHub issue fields returned HTTP " + response.statusCode());
            }
            var result = json.readTree(response.body());
            if (!result.isArray()) {
                throw new IOException("Unexpected issue field response");
            }
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }
}
