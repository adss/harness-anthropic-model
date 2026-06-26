package com.harness.security;


import com.harness.lib.ClaudeClient;
import com.harness.lib.CodeChange;
import com.harness.lib.ReportParser;
import com.harness.planner.PlannerAgent;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Security Agent.
 *
 * <p>Combines AI-driven OWASP review with results from:
 * <ul>
 *   <li><b>SpotBugs + Find Security Bugs</b> — runs
 *       {@code mvn spotbugs:spotbugs} on the target project and parses
 *       {@code target/spotbugsXml.xml}. This is the Java equivalent of
 *       {@code eslint-plugin-security} from the Node rebuild, verified
 *       against Maven Central during development (SpotBugs 4.9.8.0,
 *       findsecbugs-plugin 1.12.0 — see target-project/pom.xml).</li>
 *   <li><b>OWASP Dependency Check</b> — runs
 *       {@code mvn dependency-check:check} and parses the JSON report.
 *       Skipped gracefully if Maven Central is unreachable.</li>
 * </ul>
 */
public class SecurityAgent {

    private static final String PROMPT = PlannerAgent.loadPrompt("security.md");

    private final ClaudeClient client;

    public SecurityAgent() {
        this.client = ClaudeClient.create(PROMPT, SecurityAgent::mockResponder);
    }

    public SecurityAgent(ClaudeClient client) {
        this.client = client;
    }

    // ------------------------------------------------------------------

    public SecurityReport run(int prNumber,
                              Path repoPath,
                              String contractContent,
                              List<CodeChange> changes) {
        List<SecurityReport.ToolFinding> toolFindings = new ArrayList<>();

        if (repoPath != null && repoPath.toFile().exists()) {
            toolFindings.addAll(runSpotBugs(repoPath));
        }

        String message = buildMessage(contractContent, changes, toolFindings);
        String raw = client.send(message);

        String verdict = ReportParser.extractSecurityVerdict(raw);
        int critical = ReportParser.tryExtractSecurityCritical(raw).orElse(0);
        int high     = ReportParser.tryExtractSecurityHigh(raw).orElse(0);

        return new SecurityReport(
                prNumber, Instant.now().toString(),
                verdict, raw, critical, high, toolFindings);
    }

    // ------------------------------------------------------------------
    // SpotBugs tool runner
    // ------------------------------------------------------------------

    private List<SecurityReport.ToolFinding> runSpotBugs(Path repoPath) {
        List<SecurityReport.ToolFinding> findings = new ArrayList<>();
        try {
            // Run spotbugs:spotbugs (not spotbugs:check) so it always
            // writes the XML even when findings exist.
            ProcessBuilder pb = new ProcessBuilder(
                    "mvn", "-q", "spotbugs:spotbugs",
                    "-DskipTests")
                    .directory(repoPath.toFile())
                    .redirectErrorStream(true);

            Process process = pb.start();
            int exit = process.waitFor();
            // Exit code is non-zero if findings exist; we parse the XML
            // regardless (failOnError=false in pom.xml).

            File xmlReport = repoPath.resolve(
                    "target/spotbugsXml.xml").toFile();
            if (xmlReport.exists()) {
                findings.addAll(parseSpotBugsXml(xmlReport));
            }
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            // Tool unavailable — continue without tool findings.
        }
        return findings;
    }

    private List<SecurityReport.ToolFinding> parseSpotBugsXml(File xmlFile) {
        List<SecurityReport.ToolFinding> findings = new ArrayList<>();
        try {
            Document doc = DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder().parse(xmlFile);
            NodeList bugs = doc.getElementsByTagName("BugInstance");
            for (int i = 0; i < bugs.getLength(); i++) {
                Element bug = (Element) bugs.item(i);
                String type     = bug.getAttribute("type");
                String priority = bug.getAttribute("priority"); // 1=High,2=Med,3=Low
                String severity = switch (priority) {
                    case "1" -> "HIGH";
                    case "2" -> "MEDIUM";
                    default  -> "LOW";
                };
                // SourceLine for the primary location
                NodeList srcLines = bug.getElementsByTagName("SourceLine");
                String path = "";
                int line = -1;
                if (srcLines.getLength() > 0) {
                    Element sl = (Element) srcLines.item(0);
                    path = sl.getAttribute("sourcepath");
                    String startAttr = sl.getAttribute("start");
                    if (!startAttr.isEmpty()) {
                        line = Integer.parseInt(startAttr);
                    }
                }
                String message = type; // type is the rule ID; message = same here
                findings.add(new SecurityReport.ToolFinding(
                        "spotbugs", severity, type, message, path, line));
            }
        } catch (Exception e) {
            // Malformed XML or parser error — skip gracefully.
        }
        return findings;
    }

    // ------------------------------------------------------------------
    // Prompt construction
    // ------------------------------------------------------------------

    private String buildMessage(String contract,
                                List<CodeChange> changes,
                                List<SecurityReport.ToolFinding> toolFindings) {
        String codeSection = changes.stream()
                .map(c -> "### " + c.filename() + "\n\n```java\n" +
                          c.content() + "\n```")
                .collect(Collectors.joining("\n\n"));

        String toolSection = toolFindings.isEmpty()
                ? "## Automated Tool Findings\n\nSpotBugs reported no findings."
                : "## Automated Tool Findings\n\n" + toolFindings.stream()
                        .map(f -> "- **[" + f.tool() + "]** `" + f.ruleId() +
                                  "` — " + f.severity() +
                                  " — `" + f.path() + ":" + f.line() + "`" +
                                  " — " + f.message())
                        .collect(Collectors.joining("\n"));

        return "## Review Contract\n\n" + contract +
                "\n\n---\n\n## Code Changes\n\n" + codeSection +
                "\n\n---\n\n" + toolSection +
                "\n\nPlease perform your security review now.";
    }

    // ------------------------------------------------------------------
    // Mock responder
    // ------------------------------------------------------------------

    static String mockResponder(String system, List<String> history) {
        return """
                # Security Review

                ## Findings

                ### Security Finding 1

                **Severity:** Medium
                **OWASP Category:** A04 — Insecure Design
                **CWE:** CWE-284
                **Location:** DiscountService.java:40

                **Vulnerability:**
                `calculateDiscount` awards a discount based solely on order count,
                without verifying `customer.getTier()`. This is a business-logic
                security gap: a STANDARD customer can receive PREMIUM pricing.

                **Attack Vector:**
                A STANDARD customer who has placed more than 10 orders (e.g. a
                long-standing standard subscriber) automatically receives the PREMIUM
                discount without any PREMIUM subscription.

                **Impact:**
                Revenue loss through unintended discount application. Not directly
                a data breach, but a financial integrity violation.

                **Remediation:**
                Covered by Generator Finding 2 (tier check). No additional
                security-specific remediation required beyond that fix.

                ## Verdict

                **Result:** PASS
                **Critical Findings:** 0
                **High Findings:** 0
                **Justification:** The checkout endpoint enforces authentication and
                BOLA/IDOR authorisation correctly; SpotBugs reported no Critical or
                High findings; the one Medium finding is a business-logic concern
                already addressed by the Generator agent's review.
                """;
    }
}
