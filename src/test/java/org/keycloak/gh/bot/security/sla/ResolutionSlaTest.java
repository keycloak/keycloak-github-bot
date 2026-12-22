package org.keycloak.gh.bot.security.sla;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ResolutionSlaTest {
    private static final LocalDate FRIDAY = LocalDate.of(2026, 1, 2);
    private final KevCatalog catalog = mock(KevCatalog.class);
    private final ResolutionSla sla = new ResolutionSla(catalog, Optional.of(Set.of("2026-01-05")));

    @ParameterizedTest
    @CsvSource({
            "critical, 2026-01-14",
            "high, 2026-01-23",
            "important, 2026-01-23",
            "medium, 2026-03-03",
            "moderate, 2026-03-03",
            "low, 2026-04-02"
    })
    void appliesSeverityAndOnlySkipsWeekendsAndHolidaysForBusinessDays(String severity, LocalDate expected)
            throws IOException {
        assertEquals(expected, sla.dueDate(FRIDAY, Set.of("kind/cve", "severity/" + severity), "Report"));
    }

    @Test
    void kevUsesCatalogDateRegardlessOfSeverityAndRequestDate() throws IOException {
        when(catalog.dateAdded("CVE-2025-1234")).thenReturn(Optional.of(FRIDAY));
        assertEquals(LocalDate.of(2026, 1, 8), sla.dueDate(FRIDAY.plusDays(90),
                Set.of("severity/kev", "severity/critical"), "[CVE-2025-1234] Report"));
    }

    @Test
    void noFallbackWhenKevDateOrIdentifierIsMissing() {
        var labels = Set.of("severity/kev", "severity/low");
        for (String title : Set.of("[CVE-TBD] Report", "CVE-2025-1234", "CVE-2025-1234 CVE-2025-5678")) {
            assertThrows(ResolutionSla.MissingInput.class, () -> sla.dueDate(FRIDAY, labels, title));
        }
    }

    @Test
    void missingAmbiguousAndUnknownSeverityRequireFollowUp() {
        for (var labels : Set.of(Set.of("kind/cve"), Set.of("severity/low", "severity/high"), Set.of("severity/none"))) {
            assertThrows(ResolutionSla.MissingInput.class, () -> sla.dueDate(FRIDAY, labels, "Report"));
        }
    }

    @Test
    void readsDateAddedForExactCveInsteadOfCatalogDueDate() throws IOException {
        var data = """
                {"vulnerabilities":[
                    {"cveID":"CVE-2025-12345","dateAdded":"2025-01-01"},
                    {"cveID":"CVE-2025-1234","dateAdded":"2026-01-02","dueDate":"2026-02-20"}
                ]}
                """.getBytes(StandardCharsets.UTF_8);
        assertEquals(Optional.of(FRIDAY), KevCatalog.findDate(data, "CVE-2025-1234"));
        assertEquals(Optional.empty(), KevCatalog.findDate(data, "CVE-2025-3333"));
    }
}
