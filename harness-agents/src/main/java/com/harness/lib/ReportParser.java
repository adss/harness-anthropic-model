package com.harness.lib;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Centralised utilities for extracting structured fields from the Markdown
 * reports produced by each agent.
 *
 * <h2>Why this exists</h2>
 *
 * <p>Every extraction method either returns its value or throws
 * {@link ReportParseException} — never silently returns a default.
 * A malformed Evaluator response that omits {@code **Overall:**} must
 * be a loud, distinct failure, not indistinguishable from a real FAIL.
 */
public final class ReportParser {

    private static final Pattern SEVERITY_LINE = Pattern.compile(
            "Critical:\\s*(\\d+)\\s*\\|\\s*High:\\s*(\\d+)\\s*\\|" +
            "\\s*Medium:\\s*(\\d+)\\s*\\|\\s*Low:\\s*(\\d+)" +
            "(?:\\s*\\|\\s*Info:\\s*(\\d+))?",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern TOTAL_FINDINGS = Pattern.compile(
            "Total findings:\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    private static final Pattern RECOMMENDATION = Pattern.compile(
            "Recommendation:\\s*(APPROVE_WITH_CHANGES|REJECT)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern SECURITY_VERDICT = Pattern.compile(
            "\\*\\*Result:\\*\\*\\s*(PASS|FAIL)", Pattern.CASE_INSENSITIVE);

    private static final Pattern SECURITY_CRITICAL = Pattern.compile(
            "\\*\\*Critical Findings:\\*\\*\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    private static final Pattern SECURITY_HIGH = Pattern.compile(
            "\\*\\*High Findings:\\*\\*\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    private static final Pattern OVERALL_VERDICT = Pattern.compile(
            "\\*\\*Overall:\\*\\*\\s*(PASS|FAIL)", Pattern.CASE_INSENSITIVE);

    private static final Pattern SECTION_HEADING = Pattern.compile(
            "^##\\s+(.+)$", Pattern.MULTILINE);

    private static final Pattern RISK_LEVEL = Pattern.compile(
            "\\b(LOW|MEDIUM|HIGH|CRITICAL)\\b", Pattern.CASE_INSENSITIVE);

    // ------------------------------------------------------------------

    /**
     * Extracts severity counts from a Generator report Summary.
     *
     * @return map with keys {@code critical, high, medium, low, info}
     * @throws ReportParseException if the summary line is absent
     */
    public static Map<String, Integer> extractSeverityCounts(String report) {
        Matcher m = SEVERITY_LINE.matcher(report);
        if (!m.find()) {
            throw new ReportParseException(
                    "Could not find 'Critical: N | High: N | Medium: N | Low: N' " +
                    "in the Generator report.");
        }
        Map<String, Integer> counts = new HashMap<>();
        counts.put("critical", Integer.parseInt(m.group(1)));
        counts.put("high",     Integer.parseInt(m.group(2)));
        counts.put("medium",   Integer.parseInt(m.group(3)));
        counts.put("low",      Integer.parseInt(m.group(4)));
        counts.put("info",     m.group(5) != null ? Integer.parseInt(m.group(5)) : 0);
        return counts;
    }

    /**
     * Extracts total findings. Falls back to summing severity counts if the
     * explicit line is absent.
     */
    public static int extractTotalFindings(String report,
                                           Map<String, Integer> counts) {
        Matcher m = TOTAL_FINDINGS.matcher(report);
        return m.find()
                ? Integer.parseInt(m.group(1))
                : counts.values().stream().mapToInt(Integer::intValue).sum();
    }

    /**
     * Extracts the Generator recommendation.
     *
     * @throws ReportParseException if neither value is found
     */
    public static String extractRecommendation(String report) {
        Matcher m = RECOMMENDATION.matcher(report);
        if (!m.find()) {
            throw new ReportParseException(
                    "Could not find 'Recommendation: APPROVE_WITH_CHANGES' or " +
                    "'Recommendation: REJECT' in the Generator report.");
        }
        return m.group(1).toUpperCase();
    }

    /**
     * Extracts the Security agent verdict.
     *
     * @throws ReportParseException if not found — must never default to PASS
     */
    public static String extractSecurityVerdict(String report) {
        Matcher m = SECURITY_VERDICT.matcher(report);
        if (!m.find()) {
            throw new ReportParseException(
                    "Could not find '**Result:** PASS' or '**Result:** FAIL' " +
                    "in the Security report.");
        }
        return m.group(1).toUpperCase();
    }

    /** Optional supplementary count — binding decision is the verdict line. */
    public static Optional<Integer> tryExtractSecurityCritical(String report) {
        Matcher m = SECURITY_CRITICAL.matcher(report);
        return m.find() ? Optional.of(Integer.parseInt(m.group(1))) : Optional.empty();
    }

    /** Optional supplementary count. */
    public static Optional<Integer> tryExtractSecurityHigh(String report) {
        Matcher m = SECURITY_HIGH.matcher(report);
        return m.find() ? Optional.of(Integer.parseInt(m.group(1))) : Optional.empty();
    }

    /**
     * Extracts the Evaluator overall verdict — THE MERGE GATE.
     *
     * @throws ReportParseException if not found; a missing verdict must NEVER
     *         default to PASS or FAIL
     */
    public static String extractOverallVerdict(String report) {
        Matcher m = OVERALL_VERDICT.matcher(report);
        if (!m.find()) {
            throw new ReportParseException(
                    "Could not find '**Overall:** PASS' or '**Overall:** FAIL' " +
                    "in the Evaluator report. Refusing to treat this as approval.");
        }
        return m.group(1).toUpperCase();
    }

    /**
     * Extracts a named {@code ##} section, returning its text up to the
     * next heading or end of document. Returns empty string if not found.
     */
    public static String extractSection(String report, String heading) {
        Pattern start = Pattern.compile(
                "^##\\s+" + Pattern.quote(heading) + "\\s*$",
                Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);
        Matcher sm = start.matcher(report);
        if (!sm.find()) return "";

        int contentStart = sm.end();
        Matcher nm = SECTION_HEADING.matcher(report);
        int contentEnd = report.length();
        if (nm.find(contentStart)) {
            contentEnd = nm.start();
        }
        return report.substring(contentStart, contentEnd).strip();
    }

    /**
     * Splits a Markdown section into individual bullet items,
     * stripping leading {@code -}, {@code *}, or {@code •} markers.
     */
    public static List<String> extractBulletList(String sectionText) {
        return Arrays.stream(sectionText.split("\\R"))
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .map(line -> line.replaceFirst("^[-*•]\\s*", ""))
                .filter(line -> !line.isEmpty())
                .collect(Collectors.toList());
    }

    /**
     * Extracts the risk level from a Planner contract.
     * Searches {@code ## Risk Level} section first, then full document.
     * Defaults to {@code "MEDIUM"} if nothing matches.
     */
    public static String extractRiskLevel(String contract) {
        String section = extractSection(contract, "Risk Level");
        String haystack = section.isEmpty() ? contract : section;
        Matcher m = RISK_LEVEL.matcher(haystack);
        return m.find() ? m.group(1).toUpperCase() : "MEDIUM";
    }

    private ReportParser() {}
}
