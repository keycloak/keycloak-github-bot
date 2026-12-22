package org.keycloak.gh.bot.security.sla;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.keycloak.gh.bot.security.common.Constants;

import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@ApplicationScoped
class ResolutionSla {
    private final KevCatalog catalog;
    private final Set<LocalDate> holidays;

    @Inject
    ResolutionSla(KevCatalog catalog, @ConfigProperty(name = "bot.security.sla.holidays") Optional<Set<String>> holidays) {
        this.catalog = catalog;
        this.holidays = holidays.orElse(Set.of()).stream().map(LocalDate::parse).collect(Collectors.toSet());
    }

    LocalDate dueDate(LocalDate requested, Collection<String> labels, String title) throws IOException {
        var severities = labels.stream()
                .map(label -> label.toLowerCase(Locale.ROOT))
                .filter(label -> label.startsWith("severity/"))
                .collect(Collectors.toSet());

        if (severities.contains("severity/kev")) {
            var ids = Constants.CVE_PATTERN.matcher(title).results().map(match -> match.group()).distinct().toList();
            if (ids.size() != 1) {
                throw new MissingInput("Include a single CVE ID in the issue title for the KEV lookup.");
            }
            var added = catalog.dateAdded(ids.get(0))
                    .orElseThrow(() -> new MissingInput("The CISA KEV catalog has no entry date for " + ids.get(0) + "."));
            return businessDaysAfter(added, 3);
        }

        if (severities.size() != 1) {
            throw new MissingInput("Apply exactly one severity label.");
        }
        return switch (severities.iterator().next()) {
            case "severity/critical" -> businessDaysAfter(requested, 7);
            case "severity/high", "severity/important" -> requested.plusDays(21);
            case "severity/medium", "severity/moderate" -> requested.plusDays(60);
            case "severity/low" -> requested.plusDays(90);
            default -> throw new MissingInput("Apply a supported severity label.");
        };
    }

    private LocalDate businessDaysAfter(LocalDate date, int days) {
        while (days > 0) {
            date = date.plusDays(1);
            if (date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY
                    && !holidays.contains(date)) {
                days--;
            }
        }
        return date;
    }

    static class MissingInput extends RuntimeException {
        MissingInput(String message) {
            super(message);
        }
    }
}
