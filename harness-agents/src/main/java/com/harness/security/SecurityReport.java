package com.harness.security;

import java.util.List;

/**
 * The security review report produced by {@link SecurityAgent}.
 *
 * @param prNumber     the PR number
 * @param generatedAt  ISO-8601 timestamp
 * @param verdict      "PASS" or "FAIL"
 * @param content      full Markdown report text
 * @param critical     number of Critical-severity findings
 * @param high         number of High-severity findings
 * @param toolFindings findings from automated tool runs (SpotBugs, etc.)
 */
public record SecurityReport(
        int prNumber,
        String generatedAt,
        String verdict,
        String content,
        int critical,
        int high,
        List<ToolFinding> toolFindings
) {
    public boolean passed() {
        return "PASS".equals(verdict);
    }

    /**
     * A single finding from an automated security tool.
     *
     * @param tool     tool name (e.g. "spotbugs", "dependency-check")
     * @param severity severity string (e.g. "HIGH", "MEDIUM")
     * @param ruleId   rule or bug pattern identifier
     * @param message  human-readable description
     * @param path     file path where the finding was raised
     * @param line     line number, or -1 if not available
     */
    public record ToolFinding(
            String tool,
            String severity,
            String ruleId,
            String message,
            String path,
            int line
    ) {}
}
