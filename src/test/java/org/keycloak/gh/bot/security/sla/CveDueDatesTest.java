package org.keycloak.gh.bot.security.sla;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.quarkiverse.githubapp.InstallationTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.gh.bot.GitHubInstallationProvider;
import org.kohsuke.github.GHAppInstallation;
import org.kohsuke.github.GHEventPayload;
import org.kohsuke.github.GHIssue;
import org.kohsuke.github.GHIssueComment;
import org.kohsuke.github.GHLabel;
import org.kohsuke.github.GHRepository;
import org.kohsuke.github.GitHub;

import java.io.IOException;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CveDueDatesTest {
    private static final String REPO = "keycloak/keycloak-private";
    private static final String PATH = "/repos/" + REPO + "/issues/42/issue-field-values";
    private final GHEventPayload.IssueComment event = mock(GHEventPayload.IssueComment.class);
    private final GHRepository repository = mock(GHRepository.class);
    private final GHIssue issue = mock(GHIssue.class, RETURNS_DEEP_STUBS);
    private final GHIssueComment receipt = mock(GHIssueComment.class);
    private final AtomicReference<String> body = new AtomicReference<>();
    private final List<String> writes = new CopyOnWriteArrayList<>();
    private final CveDueDates dates = new CveDueDates();
    private HttpServer server;
    private volatile String value;
    private volatile int postStatus = 200;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/orgs/keycloak/issue-fields", exchange -> {
            byte[] json = """
                    [{"name":"Other","id":2,"data_type":"date"},{"name":"Due date","id":7,"data_type":"date"}]
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, json.length);
            exchange.getResponseBody().write(json);
            exchange.close();
        });
        server.createContext(PATH, exchange -> {
            try (exchange) {
                int status = 200;
                if (exchange.getRequestMethod().equals("POST")) {
                    String posted = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    writes.add(posted);
                    status = postStatus;
                    if (status == 200) {
                        value = new ObjectMapper().readTree(posted).at("/issue_field_values/0/value").asText();
                    }
                }
                String json = value == null ? "[]" : """
                        [{"issue_field_name":"Due date","issue_field_id":7,"data_type":"date","value":"%s"}]
                        """.formatted(value);
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();

        var token = mock(InstallationTokenProvider.InstallationToken.class);
        when(token.token()).thenReturn("test");
        dates.field = new IssueDueDate();
        dates.field.endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
        dates.field.tokens = id -> token;
        dates.sla = new ResolutionSla(mock(KevCatalog.class), Optional.empty());
        dates.installations = mock(GitHubInstallationProvider.class);
        when(dates.installations.getBotLogin()).thenReturn("bot[bot]");
        dates.privateRepository = REPO;
        dates.enabled = true;

        var payload = GitHub.offline().parseEventPayload(new StringReader("""
                {"repository":{"full_name":"keycloak/keycloak-private"},"issue":{"number":42},
                 "comment":{"node_id":"IC_123","created_at":"2026-09-03T23:59:59Z"}}
                """), GHEventPayload.IssueComment.class);
        when(event.getComment()).thenReturn(payload.getComment());
        when(event.getIssue()).thenReturn(issue);
        when(event.getRepository()).thenReturn(repository);
        when(event.getInstallation()).thenReturn(new GHAppInstallation());
        when(repository.getFullName()).thenReturn(REPO);
        when(repository.getIssue(42)).thenReturn(issue);
        when(issue.getNumber()).thenReturn(42);
        when(issue.comment(anyString())).thenAnswer(call -> {
            body.set(call.getArgument(0));
            return receipt;
        });
        when(receipt.getUserName()).thenReturn("bot[bot]");
        when(receipt.getBody()).thenAnswer(call -> body.get());
        doAnswer(call -> {
            body.set(call.getArgument(0));
            return null;
        }).when(receipt).update(anyString());
        var comments = issue.queryComments().list().iterator();
        when(comments.hasNext()).thenReturn(true, false);
        when(comments.next()).thenReturn(receipt);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private GHLabel severity(String name) {
        GHLabel label = mock(GHLabel.class);
        when(label.getName()).thenReturn("severity/" + name);
        when(issue.getLabels()).thenReturn(List.of(label));
        return label;
    }

    @Test
    void writesOnlyDueDateFromUtcCommentDate() throws Exception {
        severity("high");
        dates.sent(event);

        assertEquals("2026-09-24", value);
        var json = new ObjectMapper();
        assertEquals(json.readTree("""
                {"issue_field_values":[{"field_id":7,"value":"2026-09-24"}]}
                """), json.readTree(writes.get(0)));
        assertTrue(dates.isRedelivery(receipt, "IC_123"));
        assertFalse(dates.isRedelivery(receipt, "IC_456"));
        assertFalse(body.get().contains("Retry"));
    }

    @Test
    void manualDueDateSurvivesEvenWithoutSeverity() throws Exception {
        value = "2026-06-30";
        dates.sent(event);
        assertTrue(writes.isEmpty());
        assertFalse(body.get().contains("Retry"));
    }

    @Test
    void completedRequestDoesNotRestoreADateClearedByAMaintainer() throws Exception {
        severity("high");
        dates.sent(event);
        value = null;
        dates.retry(event, issue);
        assertEquals(1, writes.size());
        assertNull(value);
    }

    @Test
    void severityAddedLaterUsesOriginalRequestDate() throws Exception {
        when(issue.getLabels()).thenReturn(List.of());
        dates.sent(event);
        assertTrue(body.get().contains("severity"));
        assertTrue(writes.isEmpty());

        var change = mock(GHEventPayload.Issue.class);
        when(change.getRepository()).thenReturn(repository);
        when(change.getIssue()).thenReturn(issue);
        when(change.getInstallation()).thenReturn(new GHAppInstallation());
        var high = severity("high");
        when(change.getLabel()).thenReturn(high);
        dates.labeled(change);

        assertEquals("2026-09-24", value);
        assertFalse(body.get().contains("Retry"));
        verify(issue).comment(anyString());
    }

    @Test
    void failedWriteIsVisibleAndRetryUsesOriginalDate() throws Exception {
        severity("high");
        postStatus = 503;
        dates.sent(event);
        assertTrue(body.get().contains("@security due-date"));
        assertNull(value);

        postStatus = 200;
        assertTrue(dates.retry(event, issue));
        assertEquals("2026-09-24", value);
        assertEquals(2, writes.size());
        assertFalse(body.get().contains("Retry"));
    }

    @Test
    void onlyAcceptsBotReceipts() throws IOException {
        body.set("<!-- secalert-request:IC_123:2026-09-03:pending -->");
        when(receipt.getUserName()).thenReturn("someone");
        assertFalse(dates.retry(event, issue));
        assertTrue(writes.isEmpty());
    }
}
