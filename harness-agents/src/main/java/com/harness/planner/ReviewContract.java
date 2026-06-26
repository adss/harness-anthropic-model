package com.harness.planner;

import java.util.List;

/**
 * The Review Contract produced by {@link PlannerAgent}.
 *
 * <p>Governs all subsequent review phases: the Generator, Security, and
 * Evaluator agents all receive this contract and must respect every
 * criterion it defines.
 *
 * @param prNumber       the PR number
 * @param generatedAt    ISO-8601 timestamp of contract generation
 * @param content        the full Markdown contract text
 * @param riskLevel      one of LOW, MEDIUM, HIGH, CRITICAL
 * @param requiredChecks list of check IDs that must pass (e.g.
 *                       "unit_tests", "coverage", "security_scan")
 */
public record ReviewContract(
        int prNumber,
        String generatedAt,
        String content,
        String riskLevel,
        List<String> requiredChecks
) {
}
