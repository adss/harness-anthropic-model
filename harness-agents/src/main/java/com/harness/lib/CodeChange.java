package com.harness.lib;

/**
 * A single file change as passed to the Generator agent for review.
 *
 * @param filename  relative path within the repository
 * @param content   full file content at the time of review
 * @param additions number of lines added (informational, from PR metadata)
 * @param deletions number of lines deleted (informational, from PR metadata)
 */
public record CodeChange(
        String filename,
        String content,
        int additions,
        int deletions
) {
    public CodeChange(String filename, String content) {
        this(filename, content, 0, 0);
    }
}
