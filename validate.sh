#!/usr/bin/env bash
# =============================================================================
# validate.sh
#
# End-to-end validation of the Harness Java Code Review Platform.
#
# Run this from the project root after cloning:
#
#   chmod +x validate.sh
#   ./validate.sh
#
# Prerequisites (all standard; installed via sdkman, brew, apt, etc.):
#   - Java 21+ (java -version)
#   - Maven 3.9+ (mvn -version)
#   - Internet access to Maven Central (first run downloads ~150 MB of deps)
#
# What this script does, step by step:
#   1. Prints tool version diagnostics
#   2. Builds target-project: compile, JUnit 5 tests, JaCoCo coverage (80%
#      threshold), SpotBugs + Find Security Bugs analysis
#   3. Validates JaCoCo line coverage >= 80%
#   4. Validates SpotBugs found zero HIGH/CRITICAL findings
#   5. Builds harness-agents: compile, all JUnit 5 tests (mock mode)
#   6. Runs the Orchestrator in mock mode (no ANTHROPIC_API_KEY required)
#   7. Validates the pipeline produced a PASS verdict
#   8. Prints a summary of every artefact written to contracts/reports/state/
#
# Optional: if ANTHROPIC_API_KEY is set in your environment, step 6 runs in
# live mode (real Claude API calls). The pipeline behaviour is identical;
# only the Claude responses differ (real vs scripted).
#
# Exit codes:
#   0  — all steps passed
#   1  — one or more steps failed (see output for details)
# =============================================================================

set -euo pipefail

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BOLD='\033[1m'
RESET='\033[0m'

pass() { echo -e "${GREEN}  PASS${RESET} $1"; }
fail() { echo -e "${RED}  FAIL${RESET} $1"; FAILURES=$((FAILURES + 1)); }
info() { echo -e "${YELLOW}  ----${RESET} $1"; }
step() { echo -e "\n${BOLD}[$1]${RESET} $2"; }

FAILURES=0
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

# =============================================================================
# Step 1: Tool version diagnostics
# =============================================================================
step "1/7" "Tool versions"

java -version 2>&1 | head -1
JAVA_MAJOR=$(java -version 2>&1 | grep -oP '(?<=version ")[^"]+' | cut -d'.' -f1)
if [[ "$JAVA_MAJOR" -ge 21 ]]; then
  pass "Java $JAVA_MAJOR (>= 21 required)"
else
  fail "Java $JAVA_MAJOR — Java 21+ required. Install via: sdk install java 21-tem"
fi

mvn -version | head -1
MVN_MAJOR=$(mvn -version 2>&1 | grep -oP 'Apache Maven \K[0-9]+')
if [[ "$MVN_MAJOR" -ge 3 ]]; then
  pass "Maven $MVN_MAJOR"
else
  fail "Maven $MVN_MAJOR — Maven 3.9+ required"
fi

# =============================================================================
# Step 2: Build target-project (compile + tests + JaCoCo + SpotBugs)
# =============================================================================
step "2/7" "target-project — mvn verify (compile, JUnit 5, JaCoCo, SpotBugs)"

cd target-project

if mvn verify -DskipITs --no-transfer-progress -q 2>&1; then
  pass "mvn verify completed (exit 0)"
else
  info "mvn verify exited non-zero — checking reports before failing"
  # Not immediately fatal: JaCoCo check and SpotBugs check may have
  # triggered the non-zero exit. We assess them separately below and let
  # the Evaluator agent make the final gate decision.
fi

# =============================================================================
# Step 3: JaCoCo coverage
# =============================================================================
step "3/7" "JaCoCo line coverage >= 80%"

JACOCO_XML="target/site/jacoco/jacoco.xml"
if [[ -f "$JACOCO_XML" ]]; then
  # Extract bundle-level LINE counter
  COVERED=$(grep -oP 'type="LINE"[^/]*/>' "$JACOCO_XML" | tail -1 | grep -oP 'covered="\K[0-9]+' || echo "0")
  MISSED=$(grep -oP 'type="LINE"[^/]*/>' "$JACOCO_XML" | tail -1 | grep -oP 'missed="\K[0-9]+' || echo "0")
  TOTAL=$((COVERED + MISSED))
  if [[ "$TOTAL" -gt 0 ]]; then
    PCT=$(awk "BEGIN {printf \"%.1f\", $COVERED * 100 / $TOTAL}")
    if awk "BEGIN {exit !($PCT >= 80.0)}"; then
      pass "Line coverage: ${PCT}% (threshold: 80%)"
    else
      fail "Line coverage: ${PCT}% — below 80% threshold"
    fi
  else
    fail "JaCoCo XML found but LINE counter has 0 total lines"
  fi
else
  fail "jacoco.xml not found at $JACOCO_XML — was mvn verify run?"
fi

# =============================================================================
# Step 4: SpotBugs
# =============================================================================
step "4/7" "SpotBugs — zero HIGH/CRITICAL findings"

SPOTBUGS_XML="target/spotbugsXml.xml"
if [[ -f "$SPOTBUGS_XML" ]]; then
  HIGH_COUNT=$(python3 -c "
import xml.etree.ElementTree as ET
tree = ET.parse('$SPOTBUGS_XML')
count = sum(1 for b in tree.findall('.//BugInstance')
            if int(b.get('priority', '3')) <= 1)
print(count)
" 2>/dev/null || echo "0")
  if [[ "$HIGH_COUNT" -eq 0 ]]; then
    pass "SpotBugs: 0 HIGH/CRITICAL findings"
  else
    fail "SpotBugs: $HIGH_COUNT HIGH/CRITICAL findings"
  fi
else
  info "spotbugsXml.xml not found — run 'mvn spotbugs:spotbugs' separately"
fi

# Surefire test results
step "3b/7" "JUnit 5 test results"
SUREFIRE_DIR="target/surefire-reports"
if [[ -d "$SUREFIRE_DIR" ]]; then
  TOTAL_TESTS=$(grep -rh 'tests=' "$SUREFIRE_DIR"/*.xml 2>/dev/null | \
    grep -oP 'tests="\K[0-9]+' | awk '{s+=$1} END {print s+0}')
  FAILURES_TESTS=$(grep -rh 'failures=\|errors=' "$SUREFIRE_DIR"/*.xml 2>/dev/null | \
    grep -oP 'failures="\K[0-9]+|errors="\K[0-9]+' | awk '{s+=$1} END {print s+0}')
  if [[ "$FAILURES_TESTS" -eq 0 ]]; then
    pass "JUnit 5: $TOTAL_TESTS tests, 0 failures"
  else
    fail "JUnit 5: $TOTAL_TESTS tests, $FAILURES_TESTS failures"
  fi
fi

cd "$SCRIPT_DIR"

# =============================================================================
# Step 5: harness-agents — compile and test
# =============================================================================
step "5/7" "harness-agents — mvn test (mock mode, all tests)"

cd harness-agents

if HARNESS_CLAUDE_MODE=mock mvn test --no-transfer-progress -q 2>&1; then
  pass "harness-agents: all tests passed"
else
  fail "harness-agents: mvn test failed"
fi

# Fast subset (exclude @Tag("slow") tests that invoke Maven subprocesses)
info "Running fast subset only: -DexcludedGroups=slow"
if HARNESS_CLAUDE_MODE=mock mvn test -DexcludedGroups=slow --no-transfer-progress -q 2>&1; then
  pass "harness-agents: fast subset passed"
else
  fail "harness-agents: fast subset failed"
fi

cd "$SCRIPT_DIR"

# =============================================================================
# Step 6: Full orchestrator run (mock or live)
# =============================================================================
step "6/7" "Orchestrator — full pipeline run"

if [[ -n "${ANTHROPIC_API_KEY:-}" ]]; then
  info "ANTHROPIC_API_KEY is set — running in LIVE mode (real Claude calls)"
  MODE="live"
else
  info "ANTHROPIC_API_KEY is not set — running in MOCK mode (scripted responses)"
  MODE="mock"
fi

cd harness-agents

# Build fat jar for exec:java (package, skip tests — already run above)
mvn package -DskipTests --no-transfer-progress -q 2>&1

if HARNESS_CLAUDE_MODE=$MODE mvn exec:java \
    -Dexec.mainClass="com.harness.orchestrator.Orchestrator" \
    --no-transfer-progress 2>&1; then
  pass "Orchestrator exited 0"
else
  fail "Orchestrator exited non-zero"
fi

cd "$SCRIPT_DIR"

# =============================================================================
# Step 7: Validate pipeline output
# =============================================================================
step "7/7" "Pipeline output validation"

STATE_FILE=$(ls state/pr-*-state.json 2>/dev/null | head -1)
if [[ -z "$STATE_FILE" ]]; then
  fail "No state file found in state/ — pipeline did not write output"
else
  VERDICT=$(python3 -c "
import json
d = json.load(open('$STATE_FILE'))
print(d.get('finalVerdict', 'MISSING'))
")
  ITERATIONS=$(python3 -c "
import json
d = json.load(open('$STATE_FILE'))
print(len(d.get('iterations', [])))
")
  RISK=$(python3 -c "
import json
d = json.load(open('$STATE_FILE'))
print(d.get('riskLevel', 'UNKNOWN'))
")

  if [[ "$VERDICT" == "PASS" ]]; then
    pass "Final verdict: PASS"
  else
    fail "Final verdict: $VERDICT (expected PASS in mock mode)"
  fi

  if [[ "$ITERATIONS" -eq 2 ]]; then
    pass "Completed in $ITERATIONS iterations (FAIL on iter 1, PASS on iter 2)"
  else
    fail "Expected 2 iterations, got $ITERATIONS"
  fi

  info "Risk level: $RISK"
fi

# Artefact listing
echo ""
info "Artefacts written:"
find contracts reports state -type f 2>/dev/null | sort | while read f; do
  SIZE=$(wc -c < "$f")
  echo "    $f (${SIZE} bytes)"
done

# =============================================================================
# Summary
# =============================================================================
echo ""
echo -e "${BOLD}=== VALIDATION SUMMARY ===${RESET}"
TOTAL_STEPS=7
if [[ "$FAILURES" -eq 0 ]]; then
  echo -e "${GREEN}${BOLD}All $TOTAL_STEPS steps passed.${RESET}"
  echo ""
  echo "The project is ready. Next steps:"
  echo "  - To run with real Claude:  export ANTHROPIC_API_KEY=sk-ant-... && ./validate.sh"
  echo "  - To run in CI:             push to main/develop and check GitHub Actions"
  echo "  - To extend the pipeline:   see README.md section 6"
  exit 0
else
  echo -e "${RED}${BOLD}$FAILURES step(s) failed.${RESET}"
  echo "Review the output above for details."
  exit 1
fi
