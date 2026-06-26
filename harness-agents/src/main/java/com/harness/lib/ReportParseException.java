package com.harness.lib;

/**
 * Thrown by {@link ReportParser} when a REQUIRED structured field is absent
 * from an agent's Markdown report.
 *
 * <p>A missing field must NEVER silently default to a safe-looking value
 * (e.g. zero findings, or PASS). This exception makes the failure loud and
 * distinct from a genuine result.
 */
public class ReportParseException extends RuntimeException {

    public ReportParseException(String message) {
        super(message);
    }

    public ReportParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
