package org.keycloak.gh.bot.security.command;

import java.util.Optional;
import java.util.regex.Pattern;

/** Uses only explicit scores in the outgoing SecAlert request. Never estimates a score from a vector. */
final class CvssSeverity {
    private static final String VECTOR = "(?:CVSS(?:\\h+Score)?\\h*:\\h*)?CVSS:3\\.[01]/\\S+\\h+(?:[—–-]\\h*)?";
    private static final String FIELD = "CVSS(?:\\h+Score)?\\h*:\\s+|CVSS\\h+Score\\s+";
    private static final Pattern SCORE = Pattern.compile(
            "(?im)^\\h*(?:[-+]\\h+)?(?:" + VECTOR + "|" + FIELD + ")"
            + "\\(?\\h*(10\\.0|[0-9]\\.[0-9])(?:\\h+(Critical|High|Medium|Low))?\\h*\\)?\\h*$");

    private CvssSeverity() {
    }

    static Optional<String> fromRequest(String body) {
        var matcher = SCORE.matcher(body.replace("*", "").replace("`", ""));
        String severity = null;
        while (matcher.find()) {
            double score = Double.parseDouble(matcher.group(1));
            if (score == 0) return Optional.empty();

            String rating = ratingFor(score);
            String writtenRating = matcher.group(2);
            if (writtenRating != null && !rating.equalsIgnoreCase(writtenRating)) return Optional.empty();
            if (severity != null && !severity.equals(rating)) return Optional.empty();
            severity = rating;
        }
        return Optional.ofNullable(severity).map(rating -> "severity/" + rating);
    }

    private static String ratingFor(double score) {
        if (score >= 9) return "critical";
        if (score >= 7) return "high";
        if (score >= 4) return "medium";
        return "low";
    }
}
