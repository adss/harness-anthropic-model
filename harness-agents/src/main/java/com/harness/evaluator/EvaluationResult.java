package com.harness.evaluator;

import java.util.List;

/**
 * The production-readiness evaluation produced by {@link EvaluatorAgent}.
 *
 * @param prNumber       the PR number
 * @param generatedAt    ISO-8601 timestamp
 * @param verdict        "PASS" or "FAIL"
 * @param content        full Markdown report text
 * @param feedback       text of the "Feedback for Developer" section
 * @param blockingIssues list of blocking issues extracted from the report
 * @param metrics        the quality metrics the Evaluator assessed
 */
public record EvaluationResult(
        int prNumber,
        String generatedAt,
        String verdict,
        String content,
        String feedback,
        List<String> blockingIssues,
        QualityMetrics metrics
) {
    public boolean approved() {
        return "PASS".equals(verdict);
    }
}
