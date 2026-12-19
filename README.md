# Keycloak GitHub Bot

GitHub Application to help manage issues and PRs for the Keycloak project. 

The bot is currently deployed to https://openshift-console.osci.io/.

## What the application does

### Add area labels to bug reports

The bug issue form for the Keycloak project has a dropdown for selecting the affected area. The bot will automatically 
add the applicable `area/` when a new bug issue is created.

### Remove `status/triage` label when an issue is closed

When an issue is closed the `status/triage` label is removed from the issue.

### Link backport PRs to issues

When a PR targeting `release/*` is opened, edited, or reopened,
the bot adds it to the Development section of issues referenced by closing keywords in its description, such as `Closes #123`.
References can use `#123`, `owner/repo#123`, or `https://github.com/owner/repo/issues/123`,
but must identify issues in the PR's repository.
Linking works for open and closed issues without requiring backport labels.

### Add release label to issues when a PR is merged

When a PR is merged into `main` or a `release/*` branch, the issues it closes (from the PR description or the merge commit message)
get the next `release/` label and lose the `backport/` label of the target branch.
The branches and tags of the repository configured as `repository.mainRepository` always determine the next version, also for PRs merged in other repositories where the bot is installed.

### Set a CVE due date when requesting a CVE

After the initial `@security secalert <subject>` email succeeds, the bot fills the issue's
`Due date` field using its severity label and the [resolution SLA](https://github.com/keycloak/keycloak-private#understanding-severity-ratings).
It preserves an existing date. Follow-up emails do not change the deadline.

Any existing `severity/*` label takes precedence. If none is present, the bot looks for an explicit
CVSS score in the outgoing request, such as `CVSS: 7.5 High` or a CVSS 3.1 vector followed by
`(5.4 Medium)` or `— 5.4 Medium`. It assigns low (0.1–3.9), medium (4.0–6.9), high (7.0–8.9)
or critical (9.0–10.0). Without a usable score, severity and an empty due date stay unset.

Day one is the day after the command comment's UTC creation date. Business days exclude Saturdays,
Sundays and any dates set in `bot.security.sla.holidays` (a comma-separated list of ISO dates,
for example `2026-01-01,2026-12-25`). The default calendar excludes weekends only.

For `severity/kev`, the bot uses the date CISA added the CVE to its catalog, regardless of other labels.
It looks up a single CVE ID from the issue title in the [public KEV catalog](https://github.com/cisagov/kev-data)
downloaded from GitHub. No issue details are sent to the catalog.

The bot records the request date and any missing inputs or update failures in a comment.
Pending updates are retried when severity labels change or the CVE is assigned. Use
`@security due-date` in a new comment to retry a pending update without sending email.
Keep the bot's original comment so it can recover the request date and recognize duplicate deliveries.

The GitHub App needs access to the organization's `Due date` date field and permission to read and
update issue field values in the private repository.

## Testing changes to the application

To test changes to the application you need:

* Create a testing GitHub Application
* Install the above into a testing repository on GitHub
* A smee.io channel to receive webhooks from GitHub locally
* A `.env` file in the repository

Example `.env` file:

```
QUARKUS_GITHUB_APP_APP_ID=123456
QUARKUS_GITHUB_APP_APP_NAME=Keycloak Bot Testing
QUARKUS_GITHUB_APP_WEBHOOK_PROXY_URL=https://smee.io/1234256
QUARKUS_GITHUB_APP_WEBHOOK_SECRET=12346
QUARKUS_GITHUB_APP_PRIVATE_KEY=-----BEGIN RSA PRIVATE KEY-----\
1234256789\
-----END RSA PRIVATE KEY-----
```

When the above has been done you can run the application locally using:

```shell script
./mvnw compile quarkus:dev
```

## Related Guides

- GitHub App ([guide](https://quarkiverse.github.io/quarkiverse-docs/quarkus-github-app/dev/index.html)): Automate GitHub tasks with a GitHub App
