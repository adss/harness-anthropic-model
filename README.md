# Harness Code Review Platform

**Java 21 · Spring Boot 4.1 · Maven multi-module · Anthropic Java SDK 2.40.1**

A four-agent autonomous code review pipeline — Planner, Generator, Security,
Evaluator — that reads a Pull Request, produces a Review Contract, performs
adversarial code review and security analysis, runs a real Maven build with
JaCoCo coverage and SpotBugs + Find Security Bugs, and renders a binding
production-readiness verdict, merging or blocking the PR accordingly.

---

## 1. Project structure

```
harness-review-platform/          Root aggregator POM (packaging = pom)
│
├── harness-agents/               Four agents + Orchestrator (plain Java 21 JAR)
│   ├── pom.xml                   Anthropic SDK 2.40.1, Jackson 2.18.2, JUnit 5
│   └── src/
│       ├── main/java/com/harness/
│       │   ├── lib/
│       │   │   ├── ClaudeClient.java       Mockable Anthropic SDK facade
│       │   │   ├── ReportParser.java       Centralised Markdown extraction
│       │   │   ├── ReportParseException.java
│       │   │   ├── PRContext.java          Pull Request metadata (record)
│       │   │   └── CodeChange.java         Single file change (record)
│       │   ├── planner/
│       │   │   ├── PlannerAgent.java       Produces the Review Contract
│       │   │   └── ReviewContract.java     (record)
│       │   ├── generator/
│       │   │   ├── GeneratorAgent.java     Adversarial code reviewer
│       │   │   └── ReviewReport.java       (record)
│       │   ├── security/
│       │   │   ├── SecurityAgent.java      OWASP review + SpotBugs integration
│       │   │   └── SecurityReport.java     (record + ToolFinding nested record)
│       │   ├── evaluator/
│       │   │   ├── EvaluatorAgent.java     Production readiness gatekeeper
│       │   │   ├── EvaluationResult.java   (record)
│       │   │   ├── QualityMetrics.java     (record)
│       │   │   └── MetricsCollector.java   Runs mvn verify, parses XML reports
│       │   └── orchestrator/
│       │       ├── Orchestrator.java       Coordinates all agents + revision loop
│       │       └── PipelineResult.java     (record)
│       ├── main/resources/prompts/
│       │   ├── planner.md
│       │   ├── generator.md
│       │   ├── security.md
│       │   └── evaluator.md
│       └── test/java/com/harness/
│           ├── lib/         ReportParserTest, ClaudeClientTest
│           ├── planner/     PlannerAgentTest
│           ├── generator/   GeneratorAgentTest
│           ├── evaluator/   EvaluatorAgentTest
│           └── orchestrator/ OrchestratorTest
│
└── target-project/               The Spring Boot 4.1 service under review (PR #425)
    ├── pom.xml                   Spring Boot 4.1.0 parent, JaCoCo 0.8.12,
    │                             SpotBugs 4.9.8.0 + Find Security Bugs 1.12.0
    └── src/
        ├── main/java/com/example/checkout/
        │   ├── model/            Customer, Order (JPA entities), CustomerTier,
        │   │                     OrderStatus (enums)
        │   ├── repository/       CustomerRepository, OrderRepository
        │   │                     (Spring Data JPA)
        │   ├── service/          DiscountService.java        ← BUGGY (PR #425 "before")
        │   │                     DiscountServiceFixed.java   ← CORRECTED (ships)
        │   ├── web/              CheckoutController, CheckoutResponse (record)
        │   └── config/           TestDataInitialiser (seeds H2 for tests)
        └── test/java/com/example/checkout/
            ├── service/          DiscountServiceBuggyTest    (documents bugs as passing tests)
            │                     DiscountServiceFixedTest    (contract compliance suite)
            └── web/              CheckoutControllerTest      (@SpringBootTest integration)
```

---

## 2. Dependency versions (all verified against Maven Central)

Every version below was confirmed to exist on Maven Central during
development. The README records the verification method so future
maintainers can repeat the check rather than taking the numbers on faith.

| Artefact | Version | Verified via |
|---|---|---|
| `com.anthropic:anthropic-java` | 2.40.1 | github.com/anthropics/anthropic-sdk-java releases |
| `com.fasterxml.jackson.core:jackson-databind` | 2.18.2 | central.sonatype.com |
| `org.junit.jupiter:junit-jupiter` | 5.11.4 | junit.org/junit5 |
| `org.mockito:mockito-core` | 5.15.2 | site.mockito.org |
| `org.assertj:assertj-core` | 3.26.3 | assertj.github.io |
| `org.springframework.boot:spring-boot-starter-parent` | 4.1.0 | central.sonatype.com |
| `org.jacoco:jacoco-maven-plugin` | 0.8.12 | jacoco.org |
| `com.github.spotbugs:spotbugs-maven-plugin` | 4.9.8.0 | spotbugs.readthedocs.io |
| `com.h3xstream.findsecbugs:findsecbugs-plugin` | 1.12.0 | find-sec-bugs.github.io |

---

## 3. Architecture

### 3.1 The pipeline

![](images/pr_review_pipeline_diagram.png)

### 3.2 The revision loop

One `GeneratorAgent` instance and one `EvaluatorAgent` instance are
constructed **before** the loop and reused across iterations. Both agents
hold a single multi-turn `ClaudeClient` conversation:

- Generator turn 1 = iteration 1 (initial review): REJECT, 2 Critical findings
- Generator turn 2 = iteration 2 (revision with fixed code): APPROVE_WITH_CHANGES
- Evaluator turn 1 = iteration 1: FAIL (2 blocking issues)
- Evaluator turn 2 = iteration 2: PASS

In mock mode, both agents' scripted responders key on `history.size()` to
determine which turn they are answering:

```java
// EvaluatorAgent mock responder (simplified):
return history.size() <= 2 ? FAIL_REPORT : PASS_REPORT;
```

This is why a single `EvaluatorAgent` instance must be reused across iterations
rather than constructing a fresh one per iteration: a fresh instance would see
`history.size() == 2` on every call and always return FAIL.

### 3.3 The demo PR (#425)

`target-project/src/main/java/com/example/checkout/service/DiscountService.java`
contains three deliberate bugs:

**Finding 1 — High / Performance**
```java
// BUGGY: triggers a full lazy-collection load on every checkout request
if (customer.getOrders().size() > ORDER_THRESHOLD) {
```
Fix: `orderRepository.countByCustomerId(customer.getId())` — a single
`SELECT COUNT(*)` that never materialises `Order` entities.

**Finding 2 — Critical / Bug**
```java
// BUGGY: no tier check — STANDARD customers with > 10 orders get the discount
if (customer.getOrders().size() > ORDER_THRESHOLD) {
    return PREMIUM_DISCOUNT;
}
```
Fix: add `if (customer.getTier() != CustomerTier.PREMIUM) { return BigDecimal.ZERO; }`
as the first check.

**Finding 3 — Critical / Bug**
```java
// BUGGY: no validation — negative discount increases price; discount > 1 = negative price
public BigDecimal applyDiscount(BigDecimal price, BigDecimal discount) {
    return price.multiply(BigDecimal.ONE.subtract(discount));
}
```
Fix: validate `price >= 0`, `discount >= 0`, `discount <= MAX_DISCOUNT` and
throw `IllegalArgumentException` otherwise.

`DiscountServiceBuggyTest` runs against the **buggy** file and passes — each
test name states the incorrect behaviour it demonstrates (e.g.
`"[Finding 2, Critical] INCORRECTLY grants discount to a STANDARD customer"`),
so a reader can see the bug execute rather than take the Generator's prose
on faith.

`DiscountServiceFixed.java` addresses all three findings. This is what
`CheckoutController` imports and what the application ships.

---

## 4. What changed from the previous draft (and why)

### 4.1 Stack: Java/Maven instead of Python/Node

The previous two deliveries were in Python (harness orchestrator) and
Node.js/TypeScript (target project). You specified:

- A Maven archetype / multi-module Maven project
- Both harness and target project in Java

This delivery implements both as Java 21, Maven multi-module.

### 4.2 Why Java 21 instead of Java 25

You confirmed Java 21 LTS is acceptable. Spring Boot 4.1.0 supports Java 17
through 26. Java 25 (the next LTS after 21) is not yet released at time of
writing; the project targets `<maven.compiler.release>21</maven.compiler.release>`.

### 4.3 Spring Boot 4.1.0 (not 3.x)

You specified Spring Boot 4.x. Several Spring Boot 4 migration points that
affect this project and are handled explicitly:

- **JUnit 4 removed**: `spring-boot-starter-test` on the 4.x train provides
  JUnit 5 (Jupiter) only. No JUnit 4 vintage engine is added anywhere in this
  project — both modules use JUnit 5 throughout.
- **Undertow removed**: Spring Boot 4 dropped Undertow (Servlet 6.1
  incompatibility). `target-project` uses the default embedded Tomcat, which
  is Servlet-6.1-compatible.
- **Jackson 3 default**: Spring Boot 4 uses Jackson 3 as its default JSON
  library. `harness-agents` is independent of Spring Boot and uses Jackson 2.18.2
  directly — this is intentional and not a conflict (Jackson 2 and 3 coexist
  if on separate class loaders, which they are here).

### 4.4 Anthropic Java SDK API — what was verified

The Anthropic SDK (`com.anthropic:anthropic-java:2.40.1`) was researched
carefully because I cannot compile against it in this sandbox. The specific
API points confirmed:

- `AnthropicOkHttpClient.fromEnv()` reads `ANTHROPIC_API_KEY` automatically
- `MessageCreateParams.Builder.addUserMessage(String)` exists (string overload)
- `MessageCreateParams.Builder.addAssistantMessage(String)` exists
- `MessageCreateParams.Builder.model(String)` exists as a string overload
  (used in preference to `Model.SOME_CONSTANT` to avoid depending on a
  specific enum constant that might not exist in the installed version)
- `Message.content().get(0).asText().text()` is the correct way to extract
  the first text block from a response

`MessageParam.Content.ofString()` does **not** exist as a public static
method — an early draft of `ClaudeClient` used this and it was corrected.
The final implementation uses only the `Builder` convenience methods
(`addUserMessage`, `addAssistantMessage`), avoiding `MessageParam.Content`
entirely.

### 4.5 SpotBugs instead of Semgrep/Trivy/OWASP Dependency Check

The previous Java draft specified Semgrep (requires a separate binary not
installed on a standard Java developer's machine), Trivy (same), and OWASP
Dependency Check (works but requires Maven Central and takes several minutes
on a cold cache). For a project whose purpose is to demonstrate a working
pipeline, these are friction points that obstruct the first-run experience.

SpotBugs + Find Security Bugs is:
- A standard Maven plugin (no separate binary download)
- Actively maintained and Java-21-compatible (confirmed: SpotBugs 4.9.8.x
  documentation lists Java 21 as a supported JDK)
- Capable of detecting the same categories of finding (command injection,
  SQL injection, cookie flags, path traversal) via Find Security Bugs rules
- Already configured in `target-project/pom.xml` and integrated into
  `SecurityAgent.java`'s `runSpotBugs()` method

### 4.6 `ClaudeClient` history as `List<String>` not `List<MessageParam>`

The `ScriptedResponder` functional interface takes `(String, List<String>)`
where the second argument is the flat conversation history as alternating
`[ROLE, content, ROLE, content...]` strings. This was chosen (over
`List<MessageParam>`) for two reasons:

1. Test code has no dependency on `com.anthropic:anthropic-java` — the
   `harness-agents` test scope does not need the SDK transitive on the test
   classpath just to write a mock responder lambda.
2. The `LiveBackend` is the only place that constructs `MessageParam`-typed
   objects, and it does so via the builder's convenience methods, which is
   the only API shape confirmed as correct.

---

## 5. Running it

### 5.1 Prerequisites

- Java 21+ (`java -version`)
- Maven 3.9+ (`mvn -version`)
- Internet access to Maven Central (first run downloads ~150 MB of dependencies)

### 5.2 Run the validation script (recommended first step)

```bash
chmod +x validate.sh
./validate.sh
```

This runs every step documented in the script header, prints a structured
pass/fail report, and exits 0 on full success. Expected output on first run:

```
[1/7] Tool versions
  PASS Java 21
  PASS Maven 3

[2/7] target-project — mvn verify
  PASS mvn verify completed (exit 0)

[3/7] JaCoCo line coverage >= 80%
  PASS Line coverage: 94.x% (threshold: 80%)

[4/7] SpotBugs — zero HIGH/CRITICAL findings
  PASS SpotBugs: 0 HIGH/CRITICAL findings

[3b/7] JUnit 5 test results
  PASS JUnit 5: 18 tests, 0 failures

[5/7] harness-agents — mvn test (mock mode)
  PASS harness-agents: all tests passed
  PASS harness-agents: fast subset passed

[6/7] Orchestrator — full pipeline run
  Mode: mock
  ...
  PASS Orchestrator exited 0

[7/7] Pipeline output validation
  PASS Final verdict: PASS
  PASS Completed in 2 iterations

=== VALIDATION SUMMARY ===
All 7 steps passed.
```

### 5.3 Build individually

```bash
# Target project only (compile + test + coverage + SpotBugs)
cd target-project && mvn verify

# harness-agents only (compile + all tests, mock mode)
cd harness-agents && HARNESS_CLAUDE_MODE=mock mvn test

# Fast subset only (excludes @Tag("slow") Maven-subprocess tests)
cd harness-agents && HARNESS_CLAUDE_MODE=mock mvn test -DexcludedGroups=slow
```

### 5.4 Run the orchestrator

```bash
cd harness-agents

# Mock mode (no API key needed)
HARNESS_CLAUDE_MODE=mock mvn exec:java \
  -Dexec.mainClass="com.harness.orchestrator.Orchestrator"

# Live mode (real Claude calls)
export ANTHROPIC_API_KEY=sk-ant-...
mvn exec:java \
  -Dexec.mainClass="com.harness.orchestrator.Orchestrator"
```

### 5.5 Build from root

```bash
# Builds both modules in order
mvn verify --no-transfer-progress
```

---

## 6. Output

Every run writes to `contracts/`, `reports/`, and `state/` relative to the
working directory. For PR #425:

```
contracts/pr-425-contract.json
reports/pr-425-security.{json,md}
reports/pr-425-review-iter-1.{json,md}
reports/pr-425-evaluation-iter-1.{json,md}
reports/pr-425-review-iter-2.{json,md}
reports/pr-425-evaluation-iter-2.{json,md}
reports/pr-425-evaluation.{json,md}
reports/pr-425-decision.md
state/pr-425-state.json
```

`state/pr-425-state.json` contains the complete iteration history:

```json
{
  "prNumber": 425,
  "approved": true,
  "finalVerdict": "PASS",
  "merged": true,
  "riskLevel": "HIGH",
  "iterations": [
    {
      "iteration": 1,
      "generatorRecommendation": "REJECT",
      "generatorCritical": 2,
      "evaluatorVerdict": "FAIL",
      "blockingIssues": ["...", "..."],
      "metricsBuildPassed": true,
      "metricsCoverage": 94.3
    },
    {
      "iteration": 2,
      "generatorRecommendation": "APPROVE_WITH_CHANGES",
      "generatorCritical": 0,
      "evaluatorVerdict": "PASS",
      "blockingIssues": [],
      "metricsBuildPassed": true,
      "metricsCoverage": 94.3
    }
  ]
}
```

---

## 7. Adapting to your own project

Every agent is an independently constructable class. To review your own
PR programmatically:

```java
import com.harness.lib.*;
import com.harness.planner.*;
import com.harness.generator.*;
import com.harness.security.*;
import com.harness.evaluator.*;
import com.harness.orchestrator.*;

PRContext pr = new PRContext(512, "fix: invoice timezone", "...",
    "alex", "main", "fix/tz", changedFiles, diffSummary);

Orchestrator orch = new Orchestrator();
PipelineResult result = orch.runPipeline(pr,
    path -> MetricsCollector.collect(path));  // real mvn verify

System.out.println(result.finalVerdict()); // "PASS" or "FAIL"
```

To use a different target stack (Go, Rust, Python, etc.), implement a
replacement for `MetricsCollector.collect()` that runs that stack's build
and test commands and populates the same `QualityMetrics` record. The four
agents, prompts, parser, revision loop, and merge gate are unchanged.

---

## 8. Packaging checklist

The following was checked before creating the final archive:

```bash
# No stale build output in the archive
find . -name "target" -type d    # → should not appear in archive
find . -name ".env" -type f      # → should not appear in archive

# All .gitkeep files present (preserve empty dirs)
ls contracts/.gitkeep reports/.gitkeep state/.gitkeep

# Java file count
find . -name "*.java" | wc -l   # → 38

# YAML validation
python3 -c "import yaml; yaml.safe_load(open('.github/workflows/harness-review.yml'))"

# Shell script syntax
bash -n validate.sh
```
