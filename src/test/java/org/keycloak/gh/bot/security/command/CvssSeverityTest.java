package org.keycloak.gh.bot.security.command;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CvssSeverityTest {
    @ParameterizedTest
    @CsvSource({
            "0.1,low", "3.9,low", "4.0,medium", "6.9,medium",
            "7.0,high", "8.9,high", "9.0,critical", "10.0,critical"
    })
    void mapsScoreBoundaries(String score, String rating) {
        assertEquals(Optional.of("severity/" + rating), CvssSeverity.fromRequest("CVSS Score: " + score));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "**CVSS Score**\n\nCVSS:3.1/AV:N/AC:L/PR:L/UI:N/S:U/C:L/I:L/A:N — 5.4 Medium",
            "* **CVSS:** CVSS:3.1/AV:N/AC:L/PR:L/UI:N/S:U/C:L/I:N/A:N (4.3 Medium)",
            "* CVSS: CVSS:3.1/AV:N/AC:L/PR:L/UI:N/S:U/C:L/I:N/A:N - 4.3 Medium",
            "Summary\r\n\r\n**CVSS Score**\r\n\r\n5.4 Medium\r\n\r\nDetails",
            "CVSS: 5.4 medium",
            "- **CVSS:** `5.4`"
    })
    void recognizesSecAlertFormats(String body) {
        assertEquals(Optional.of("severity/medium"), CvssSeverity.fromRequest(body));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Please assign a CVE for release 7.5", "CVSS:3.1/AV:N/AC:L/PR:L/UI:N/S:U/C:L/I:L/A:N",
            "CVSS: 0.0", "CVSS: 10.1", "CVSS: 5.40", "CVSS: -1.0", "CVSS: 5.4 High",
            "CVSS: 7.1\nCVSS: 9.1", "CVSS: High", "> CVSS: 5.4"
    })
    void skipsMissingInvalidOrConflictingScores(String body) {
        assertEquals(Optional.empty(), CvssSeverity.fromRequest(body));
    }
}
