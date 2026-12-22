package org.keycloak.gh.bot.security.command;

import com.github.rvesse.airline.annotations.Command;
import jakarta.inject.Inject;
import org.keycloak.gh.bot.security.sla.CveDueDates;
import org.kohsuke.github.GHEventPayload;

import java.io.IOException;

@Command(name = "due-date", description = "Retry the due date update for an existing CVE request")
public class DueDateCommand extends CommandParser implements BotCommand {

    @Inject
    CveDueDates dueDates;

    @Override
    protected void execute(GHEventPayload.IssueComment payload) throws IOException {
        if (dueDates.retry(payload, payload.getIssue())) {
            success(payload);
        } else {
            fail(payload, "No recorded CVE request or the due date is still pending.");
        }
    }
}
