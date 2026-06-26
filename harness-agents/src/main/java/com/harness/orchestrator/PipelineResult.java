package com.harness.orchestrator;

import com.harness.evaluator.EvaluationResult;
import com.harness.generator.ReviewReport;
import com.harness.planner.ReviewContract;
import com.harness.security.SecurityReport;

import java.util.List;
import java.util.Map;

/**
 * Everything produced by one run of the Harness pipeline.
 *
 * @param prNumber        the PR number reviewed
 * @param contract        the Review Contract from the Planner
 * @param securityReport  the Security Agent's report
 * @param reviewReports   Generator reports, one per iteration
 * @param evaluations     Evaluator results, one per iteration
 * @param iterations      structured iteration history (for state.json)
 * @param merged          true if the merge gate approved and merged the PR
 */
public record PipelineResult(
        int prNumber,
        ReviewContract contract,
        SecurityReport securityReport,
        List<ReviewReport> reviewReports,
        List<EvaluationResult> evaluations,
        List<Map<String, Object>> iterations,
        boolean merged
) {
    public EvaluationResult finalEvaluation() {
        if (evaluations.isEmpty()) {
            throw new IllegalStateException("Pipeline has not produced an evaluation yet");
        }
        return evaluations.get(evaluations.size() - 1);
    }

    public String finalVerdict() {
        return finalEvaluation().verdict();
    }

    public boolean approved() {
        return !evaluations.isEmpty() && finalEvaluation().approved();
    }
}
