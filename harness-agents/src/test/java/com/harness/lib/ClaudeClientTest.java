package com.harness.lib;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for {@link ClaudeClient}.
 *
 * <p>Only mock-mode tests — no live API calls.
 */
class ClaudeClientTest {

    @Test
    @DisplayName("DEFAULT_MODEL is not the old invalid string 'claude-opus-4-5'")
    void defaultModelIsNotOldInvalidString() {
        assertThat(ClaudeClient.DEFAULT_MODEL).isNotEqualTo("claude-opus-4-5");
    }

    @Test
    @DisplayName("DEFAULT_MODEL matches claude-<family>-<major> pattern")
    void defaultModelMatchesPattern() {
        assertThat(ClaudeClient.DEFAULT_MODEL).matches("claude-[a-z]+-\\d+.*");
    }

    @Test
    @DisplayName("mock mode sends user message and returns scripted response")
    void mockModeReturnsScriptedResponse() {
        ClaudeClient client = ClaudeClient.mock(
                "System prompt",
                (system, history) -> "Scripted response");

        String reply = client.send("Hello");

        assertThat(reply).isEqualTo("Scripted response");
        assertThat(client.getMode()).isEqualTo("mock");
    }

    @Test
    @DisplayName("history grows with each send() — 2 entries per turn [role, content]")
    void historyGrowsPerSend() {
        ClaudeClient client = ClaudeClient.mock(
                "System",
                (sys, hist) -> "Reply");

        client.send("First");
        client.send("Second");

        // After 2 sends: [USER, first, ASSISTANT, reply, USER, second, ASSISTANT, reply] = 8
        assertThat(client.getHistory()).hasSize(8);
    }

    @Test
    @DisplayName("scripted responder receives full history on each call")
    void responderReceivesFullHistory() {
        int[] sizeHolder = {0};

        ClaudeClient client = ClaudeClient.mock(
                "System",
                (sys, hist) -> {
                    sizeHolder[0] = hist.size();
                    return "ok";
                });

        client.send("First");
        int sizeAfterFirst = sizeHolder[0];

        client.send("Second");
        int sizeAfterSecond = sizeHolder[0];

        // After first send: history passed to responder = [USER, "First"] = 2
        assertThat(sizeAfterFirst).isEqualTo(2);
        // After second send: [USER, "First", ASSISTANT, "ok", USER, "Second"] = 6
        assertThat(sizeAfterSecond).isEqualTo(6);
    }

    @Test
    @DisplayName("reset() clears history without changing mode")
    void resetClearsHistory() {
        ClaudeClient client = ClaudeClient.mock("System", (s, h) -> "ok");
        client.send("Hello");
        assertThat(client.getHistory()).isNotEmpty();

        client.reset();

        assertThat(client.getHistory()).isEmpty();
        assertThat(client.getMode()).isEqualTo("mock");
    }

    @Test
    @DisplayName("auto-selects mock when no API key and no mode env var")
    void autoSelectsMockWithoutApiKey() {
        String mode = System.getenv("HARNESS_CLAUDE_MODE");
        String key  = System.getenv("ANTHROPIC_API_KEY");

        if ((mode == null || mode.isBlank()) && (key == null || key.isBlank())) {
            ClaudeClient client = ClaudeClient.create("System", (s, h) -> "ok");
            assertThat(client.getMode()).isEqualTo("mock");
        }
    }

    @Test
    @DisplayName("history list returned by getHistory() is unmodifiable")
    void historyIsUnmodifiable() {
        ClaudeClient client = ClaudeClient.mock("S", (s, h) -> "r");
        client.send("msg");

        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> client.getHistory().add("inject"));
    }
}
