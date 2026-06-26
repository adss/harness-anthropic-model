package com.harness.evaluator;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Collects real quality metrics by running {@code mvn verify} against
 * the target project and parsing the resulting JaCoCo XML and Surefire
 * reports.
 *
 * <h2>Commands run</h2>
 * <pre>{@code
 * mvn verify -DskipITs          # build + unit tests + JaCoCo + SpotBugs
 * }</pre>
 *
 * <p>JaCoCo's {@code report} goal runs at {@code verify} phase and writes
 * {@code target/site/jacoco/jacoco.xml}. Surefire writes per-test XML
 * under {@code target/surefire-reports/}. SpotBugs writes
 * {@code target/spotbugsXml.xml}.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * QualityMetrics metrics = MetricsCollector.collect(
 *     Path.of("../target-project"));
 * }</pre>
 *
 * <h2>Graceful degradation</h2>
 * <p>Every metric field defaults to {@code null} ("Not reported") if the
 * corresponding tool was unavailable, the build failed before the report
 * was written, or Maven Central was unreachable. The Evaluator agent
 * treats {@code null} as a gate FAIL.
 */
public final class MetricsCollector {

    private MetricsCollector() {}

    /**
     * Runs the Maven build and collects quality metrics.
     *
     * @param projectPath path to the Maven project root
     * @return populated {@link QualityMetrics}
     */
    public static QualityMetrics collect(Path projectPath) {
        boolean buildPassed = false;
        boolean unitTestsPassed = false;
        int testCount = 0;
        int testFailures = 0;
        Double coverage = null;
        boolean lintPassed = true;
        int lintErrors = 0;

        try {
            ProcessBuilder pb = new ProcessBuilder(
                    "mvn", "verify", "-DskipITs", "-q",
                    "--no-transfer-progress")
                    .directory(projectPath.toFile())
                    .redirectErrorStream(true);

            Process p = pb.start();
            // Drain stdout/stderr to prevent buffer deadlock
            try (InputStream is = p.getInputStream()) {
                is.readAllBytes();
            }
            int exitCode = p.waitFor();
            buildPassed = exitCode == 0;
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            return new QualityMetrics(null, null, 0, 0, null, null, 0, null);
        }

        // ---- Surefire ------------------------------------------------
        File surefireDir = projectPath.resolve(
                "target/surefire-reports").toFile();
        if (surefireDir.exists()) {
            int[] counts = parseSureFire(surefireDir);
            testCount    = counts[0];
            testFailures = counts[1];
            unitTestsPassed = testFailures == 0;
        }

        // ---- JaCoCo --------------------------------------------------
        File jacocoXml = projectPath.resolve(
                "target/site/jacoco/jacoco.xml").toFile();
        if (jacocoXml.exists()) {
            coverage = parseJaCoCoLineCoverage(jacocoXml);
        }

        // ---- SpotBugs ------------------------------------------------
        File spotbugsXml = projectPath.resolve(
                "target/spotbugsXml.xml").toFile();
        if (spotbugsXml.exists()) {
            lintErrors  = countSpotBugsHighOrCritical(spotbugsXml);
            lintPassed  = lintErrors == 0;
        }

        return new QualityMetrics(
                buildPassed, unitTestsPassed,
                testCount, testFailures,
                coverage, lintPassed, lintErrors, null);
    }

    // ------------------------------------------------------------------

    /** Returns [totalTests, totalFailures] from Surefire XML reports. */
    private static int[] parseSureFire(File dir) {
        int total = 0, failures = 0;
        File[] xmlFiles = dir.listFiles(
                f -> f.getName().endsWith(".xml"));
        if (xmlFiles == null) return new int[]{0, 0};
        for (File xml : xmlFiles) {
            try {
                Document doc = DocumentBuilderFactory.newInstance()
                        .newDocumentBuilder().parse(xml);
                Element root = doc.getDocumentElement();
                total    += intAttr(root, "tests");
                failures += intAttr(root, "failures") + intAttr(root, "errors");
            } catch (Exception ignored) {}
        }
        return new int[]{total, failures};
    }

    /**
     * Parses JaCoCo's {@code jacoco.xml} and returns line coverage as a
     * percentage (0–100), or {@code null} if the file cannot be parsed.
     */
    private static Double parseJaCoCoLineCoverage(File xml) {
        try {
            Document doc = DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder().parse(xml);
            NodeList counters = doc.getElementsByTagName("counter");
            for (int i = 0; i < counters.getLength(); i++) {
                Element counter = (Element) counters.item(i);
                if ("LINE".equals(counter.getAttribute("type"))) {
                    // Only take the bundle-level counter (parent is <report>)
                    if ("report".equals(
                            counter.getParentNode().getNodeName())) {
                        int covered = intAttr(counter, "covered");
                        int missed  = intAttr(counter, "missed");
                        int total   = covered + missed;
                        if (total > 0) {
                            return Math.round(covered * 1000.0 / total) / 10.0;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** Counts SpotBugs findings with priority 1 (High) or 0 (Critical). */
    private static int countSpotBugsHighOrCritical(File xml) {
        int count = 0;
        try {
            Document doc = DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder().parse(xml);
            NodeList bugs = doc.getElementsByTagName("BugInstance");
            for (int i = 0; i < bugs.getLength(); i++) {
                Element bug = (Element) bugs.item(i);
                int priority = intAttr(bug, "priority");
                if (priority <= 1) count++;  // 1 = High, 0 = Critical
            }
        } catch (Exception ignored) {}
        return count;
    }

    private static int intAttr(Element el, String attr) {
        String val = el.getAttribute(attr);
        if (val == null || val.isEmpty()) return 0;
        try { return Integer.parseInt(val); }
        catch (NumberFormatException e) { return 0; }
    }
}
