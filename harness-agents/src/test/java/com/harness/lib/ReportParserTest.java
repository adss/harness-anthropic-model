package com.harness.lib;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for {@link ReportParser}.
 *
 * <p>Every {@code extract*} method that the Orchestrator treats as
 * load-bearing for a PASS/FAIL decision is tested for both the happy
 * path AND the missing/malformed path (which must throw
 * {@link ReportParseException}, never silently default).
 */
class ReportParserTest {

    // ------------------------------------------------------------------
    // extractSeverityCounts
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("extractSeverityCounts")
    class ExtractSeverityCounts {

        @Test
        void happyPath() {
            String report = "## Summary\n" +
                    "- Critical: 2 | High: 1 | Medium: 3 | Low: 0 | Info: 0\n";
            Map<String, Integer> counts = ReportParser.extractSeverityCounts(report);
            assertThat(counts).containsEntry("critical", 2)
                              .containsEntry("high", 1)
                              .containsEntry("medium", 3)
                              .containsEntry("low", 0)
                              .containsEntry("info", 0);
        }

        @Test
        void missingInfoFieldDefaultsToZero() {
            String report = "- Critical: 0 | High: 0 | Medium: 0 | Low: 0\n";
            assertThat(ReportParser.extractSeverityCounts(report))
                    .containsEntry("info", 0);
        }

        @Test
        void throwsWhenLineIsMissing() {
            assertThatExceptionOfType(ReportParseException.class)
                    .isThrownBy(() -> ReportParser.extractSeverityCounts(
                            "No structured summary here."));
        }

        @Test
        void caseInsensitive() {
            String report = "critical:1|high:2|medium:3|low:4|info:5";
            Map<String, Integer> counts = ReportParser.extractSeverityCounts(report);
            assertThat(counts.get("critical")).isEqualTo(1);
        }
    }

    // ------------------------------------------------------------------
    // extractTotalFindings
    // ------------------------------------------------------------------

    @Test
    void extractTotalFindings_explicit() {
        String report = "- Total findings: 7\n" +
                "- Critical: 1 | High: 1 | Medium: 1 | Low: 4 | Info: 0\n";
        Map<String, Integer> counts = ReportParser.extractSeverityCounts(report);
        assertThat(ReportParser.extractTotalFindings(report, counts)).isEqualTo(7);
    }

    @Test
    void extractTotalFindings_fallsBackToSum() {
        String report = "- Critical: 2 | High: 1 | Medium: 0 | Low: 0 | Info: 0\n";
        Map<String, Integer> counts = ReportParser.extractSeverityCounts(report);
        assertThat(ReportParser.extractTotalFindings(report, counts)).isEqualTo(3);
    }

    // ------------------------------------------------------------------
    // extractRecommendation
    // ------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            "Recommendation: APPROVE_WITH_CHANGES",
            "Recommendation: REJECT",
            "recommendation: reject"
    })
    void extractRecommendation_happyPath(String line) {
        String result = ReportParser.extractRecommendation(line);
        assertThat(result).isIn("APPROVE_WITH_CHANGES", "REJECT");
    }

    @Test
    void extractRecommendation_throwsWhenMissing() {
        assertThatExceptionOfType(ReportParseException.class)
                .isThrownBy(() -> ReportParser.extractRecommendation(
                        "The code looks fine to me."));
    }

    @Test
    void extractRecommendation_doesNotMatchArbitraryWords() {
        assertThatExceptionOfType(ReportParseException.class)
                .isThrownBy(() -> ReportParser.extractRecommendation(
                        "Recommendation: looks good, ship it"));
    }

    // ------------------------------------------------------------------
    // extractSecurityVerdict
    // ------------------------------------------------------------------

    @Test
    void extractSecurityVerdict_pass() {
        assertThat(ReportParser.extractSecurityVerdict("**Result:** PASS"))
                .isEqualTo("PASS");
    }

    @Test
    void extractSecurityVerdict_fail() {
        assertThat(ReportParser.extractSecurityVerdict("**Result:** FAIL"))
                .isEqualTo("FAIL");
    }

    @Test
    void extractSecurityVerdict_throwsWhenMissing() {
        assertThatExceptionOfType(ReportParseException.class)
                .isThrownBy(() -> ReportParser.extractSecurityVerdict(
                        "Looks secure to me."));
    }

    @Test
    void tryExtractSecurityCritical_present() {
        assertThat(ReportParser.tryExtractSecurityCritical(
                "**Critical Findings:** 2")).contains(2);
    }

    @Test
    void tryExtractSecurityCritical_absent() {
        assertThat(ReportParser.tryExtractSecurityCritical("**Result:** PASS"))
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // extractOverallVerdict — THE MERGE GATE
    // ------------------------------------------------------------------

    @Test
    void extractOverallVerdict_pass() {
        assertThat(ReportParser.extractOverallVerdict("**Overall:** PASS"))
                .isEqualTo("PASS");
    }

    @Test
    void extractOverallVerdict_fail() {
        assertThat(ReportParser.extractOverallVerdict("**Overall:** FAIL"))
                .isEqualTo("FAIL");
    }

    /**
     * THIS IS THE MOST IMPORTANT TEST IN THE SUITE.
     *
     * <p>A malformed Evaluator response must NEVER silently become an approval
     * or an indistinguishable FAIL. It must throw {@link ReportParseException}
     * so the Orchestrator can surface the problem loudly.
     */
    @Test
    @DisplayName("extractOverallVerdict THROWS when missing — never silently defaults")
    void extractOverallVerdict_throwsWhenMissing() {
        assertThatExceptionOfType(ReportParseException.class)
                .isThrownBy(() -> ReportParser.extractOverallVerdict(
                        "I think this PR looks good overall."))
                .withMessageContaining("Refusing to treat this as approval");
    }

    // ------------------------------------------------------------------
    // extractSection / extractBulletList
    // ------------------------------------------------------------------

    private static final String SAMPLE_REPORT = """
            # Production Readiness Report

            ## Gate Checks

            | Check | Result |
            |-------|--------|
            | Build | PASS |

            ## Blocking Issues

            - Issue one
            - Issue two
            * Issue three

            ## Feedback for Developer

            - Do this
            - Do that

            ## Verdict

            **Overall:** FAIL
            """;

    @Test
    void extractSection_middleSection() {
        String section = ReportParser.extractSection(SAMPLE_REPORT, "Blocking Issues");
        assertThat(section).contains("Issue one")
                           .contains("Issue two")
                           .doesNotContain("Do this");
    }

    @Test
    void extractSection_lastSection() {
        String section = ReportParser.extractSection(SAMPLE_REPORT, "Verdict");
        assertThat(section).contains("**Overall:** FAIL");
    }

    @Test
    void extractSection_missingReturnsEmpty() {
        assertThat(ReportParser.extractSection(SAMPLE_REPORT, "Nonexistent"))
                .isEmpty();
    }

    @Test
    void extractBulletList_stripsMarkersAndBlanks() {
        String section = ReportParser.extractSection(SAMPLE_REPORT, "Blocking Issues");
        List<String> items = ReportParser.extractBulletList(section);
        assertThat(items).containsExactly(
                "Issue one", "Issue two", "Issue three");
    }

    @Test
    void extractBulletList_none() {
        List<String> items = ReportParser.extractBulletList("- None.");
        assertThat(items).containsExactly("None.");
    }

    // ------------------------------------------------------------------
    // extractRiskLevel
    // ------------------------------------------------------------------

    @Test
    void extractRiskLevel_fromDedicatedSection() {
        String contract = "## Risk Level\n\nHIGH\n";
        assertThat(ReportParser.extractRiskLevel(contract)).isEqualTo("HIGH");
    }

    @Test
    void extractRiskLevel_defaultsMediumWhenAbsent() {
        assertThat(ReportParser.extractRiskLevel("No risk level here."))
                .isEqualTo("MEDIUM");
    }
}
