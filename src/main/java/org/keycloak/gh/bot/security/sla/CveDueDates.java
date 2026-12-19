package org.keycloak.gh.bot.security.sla;

import io.quarkiverse.githubapp.event.Issue;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import org.keycloak.gh.bot.GitHubInstallationProvider;
import org.keycloak.gh.bot.labels.Status;
import org.kohsuke.github.GHEventPayload;
import org.kohsuke.github.GHIssue;
import org.kohsuke.github.GHIssueComment;
import org.kohsuke.github.GHLabel;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.regex.Pattern;

@ApplicationScoped
public class CveDueDates {
    private static final Logger LOG = Logger.getLogger(CveDueDates.class);
    private static final Pattern RECEIPT = Pattern.compile(
            "^<!-- secalert-request:([^: ]+):(\\d{4}-\\d{2}-\\d{2}):(pending|done) -->");
    private static final String RETRY = "Retry with `@security due-date` without sending another email.";

    @Inject
    GitHubInstallationProvider installations;

    @Inject
    IssueDueDate field;

    @Inject
    ResolutionSla sla;

    @ConfigProperty(name = "repository.privateRepository")
    String privateRepository;

    @ConfigProperty(name = "bot.security.enabled", defaultValue = "true")
    boolean enabled;

    private record Request(String commandId, LocalDate date, boolean pending, GHIssueComment receipt) {
    }

    public boolean isRedelivery(GHIssueComment comment, String commandId) {
        return requestFrom(comment).filter(request -> request.commandId().equals(commandId)).isPresent();
    }

    private Optional<Request> requestFrom(GHIssueComment comment) {
        if (comment.getBody() == null) return Optional.empty();
        var match = RECEIPT.matcher(comment.getBody());
        if (!match.find() || !installations.getBotLogin().equals(comment.getUserName())) {
            return Optional.empty();
        }
        return Optional.of(new Request(match.group(1), LocalDate.parse(match.group(2)),
                "pending".equals(match.group(3)), comment));
    }

    public void sent(GHEventPayload.IssueComment event) throws IOException {
        var date = event.getComment().getCreatedAt().toInstant().atZone(ZoneOffset.UTC).toLocalDate();
        String id = event.getComment().getNodeId();
        var receipt = event.getIssue().comment(header(id, date, false) + "Updating the due date. " + RETRY);
        update(event, event.getIssue(), new Request(id, date, true, receipt));
    }

    private String header(String id, LocalDate date, boolean done) {
        return "<!-- secalert-request:%s:%s:%s -->\nCVE requested on %s (UTC). "
                .formatted(id, date, done ? "done" : "pending", date);
    }

    public boolean retry(GHEventPayload event, GHIssue issue) throws IOException {
        for (var comment : issue.queryComments().list()) {
            var request = requestFrom(comment);
            if (request.isPresent()) {
                return !request.get().pending() || update(event, issue, request.get());
            }
        }
        return false;
    }

    private boolean update(GHEventPayload event, GHIssue issue, Request request) throws IOException {
        String message;
        boolean done = false;
        try {
            var dueDate = field.setIfEmpty(event, issue.getNumber(), () -> {
                var current = event.getRepository().getIssue(issue.getNumber());
                var labels = current.getLabels().stream().map(GHLabel::getName).toList();
                return sla.dueDate(request.date(), labels, current.getTitle());
            });
            message = "Due date at processing time was " + dueDate + ".";
            done = true;
        } catch (ResolutionSla.MissingInput e) {
            message = "Due date pending. " + e.getMessage() + " " + RETRY;
        } catch (IOException | RuntimeException e) {
            LOG.errorf(e, "Could not set the due date for issue #%d", issue.getNumber());
            message = "Due date update failed. " + RETRY;
        }
        String body = header(request.commandId(), request.date(), done) + message;
        if (!body.equals(request.receipt().getBody())) {
            request.receipt().update(body);
        }
        return done;
    }

    void labeled(@Issue.Labeled GHEventPayload.Issue event) throws IOException {
        retryOnLabelChange(event);
    }

    void unlabeled(@Issue.Unlabeled GHEventPayload.Issue event) throws IOException {
        retryOnLabelChange(event);
    }

    private void retryOnLabelChange(GHEventPayload.Issue event) throws IOException {
        if (!enabled || !privateRepository.equalsIgnoreCase(event.getRepository().getFullName())) return;
        var label = event.getLabel().getName();
        if (label.startsWith("severity/") || Status.CVE_ASSIGNED.toLabel().equals(label)) {
            retry(event, event.getIssue());
        }
    }
}
