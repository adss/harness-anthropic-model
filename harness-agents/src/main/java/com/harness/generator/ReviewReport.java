package com.harness.generator;

/**
 * The code review report produced by {@link GeneratorAgent}.
 *
 * @param prNumber       the PR number
 * @param iteration      which iteration of the revision loop produced this
 * @param generatedAt    ISO-8601 timestamp
 * @param content        the full Markdown review text
 * @param recommendation "APPROVE_WITH_CHANGES" or "REJECT"
 * @param totalFindings  total number of findings
 * @param critical       number of Critical-severity findings
 * @param high           number of High-severity findings
 * @param medium         number of Medium-severity findings
 * @param low            number of Low-severity findings
 * @param info           number of Info-severity findings
 */
public record ReviewReport(
        int prNumber,
        int iteration,
        String generatedAt,
        String content,
        String recommendation,
        int totalFindings,
        int critical,
        int high,
        int medium,
        int low,
        int info
) {
    public boolean hasBlockers() {
        return critical > 0 || "REJECT".equals(recommendation);
    }
}
