package com.harness.lib;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Mockable facade over the Anthropic Java SDK (com.anthropic:anthropic-java).
 *
 * <h2>Why this exists</h2>
 * <p>Every agent uses this class instead of constructing {@link AnthropicClient}
 * directly. The facade supports two backends:
 * <ul>
 *   <li><b>Live</b> — real calls via {@link AnthropicOkHttpClient}. Used when
 *       {@code ANTHROPIC_API_KEY} is set and non-blank.</li>
 *   <li><b>Mock</b> — a {@link ScriptedResponder} returning deterministic
 *       Markdown with zero network calls. Used when {@code ANTHROPIC_API_KEY}
 *       is unset, or {@code HARNESS_CLAUDE_MODE=mock}.</li>
 * </ul>
 *
 * <h2>Conversation history</h2>
 * <p>History is stored as a flat list of alternating
 * {@code [role, content, role, content...]} string pairs. Each
 * {@link #send(String)} appends the user turn and assistant reply.
 * {@link #reset()} clears history without changing mode.
 *
 * <h2>SDK API note</h2>
 * <p>We use {@code MessageCreateParams.Builder.addUserMessage(String)} and
 * {@code addAssistantMessage(String)} to build messages — the safe,
 * string-overload convenience methods confirmed in the SDK's public API
 * surface (com.anthropic:anthropic-java:2.40.1). We do NOT use
 * {@code MessageParam.Content.ofString()} which does not exist as a public
 * static method. See README "What changed" for the source-verification record.
 *
 * <h2>Model</h2>
 * <p>{@link #DEFAULT_MODEL} is defined once here. We use
 * {@code .model(String)} (string overload) rather than
 * {@code Model.SOME_CONSTANT} so the code compiles against any SDK version
 * that supports that string overload, regardless of which enum constants
 * happen to be defined in the installed version.
 */
public final class ClaudeClient {

    /** Model used for all agent calls. Defined once — see class Javadoc. */
    public static final String DEFAULT_MODEL = "claude-sonnet-4-6";

    /**
     * Scripted responder used by the mock backend.
     * Receives (systemPrompt, conversationHistory) and returns the
     * assistant's text for that turn.
     *
     * <p>History format: alternating {@code ["USER", text, "ASSISTANT", text, ...]}
     * — simple strings rather than SDK types so tests have no SDK dependency.
     */
    @FunctionalInterface
    public interface ScriptedResponder
            extends BiFunction<String, List<String>, String> {
    }

    // ------------------------------------------------------------------

    private final String systemPrompt;
    private final String model;
    private final long maxTokens;
    private final Backend backend;

    /**
     * Conversation history as alternating [role, content] pairs.
     * "USER" or "ASSISTANT" for role.
     */
    private final List<String> history = new ArrayList<>();

    // ------------------------------------------------------------------

    private ClaudeClient(String systemPrompt, String model,
                         long maxTokens, Backend backend) {
        this.systemPrompt = systemPrompt;
        this.model        = model;
        this.maxTokens    = maxTokens;
        this.backend      = backend;
    }

    /** Auto-selects live/mock mode based on environment. */
    public static ClaudeClient create(String systemPrompt,
                                      ScriptedResponder mockResponder) {
        return create(systemPrompt, mockResponder, DEFAULT_MODEL, 4096L);
    }

    /** Full factory with explicit model and token limit. */
    public static ClaudeClient create(String systemPrompt,
                                      ScriptedResponder mockResponder,
                                      String model, long maxTokens) {
        String modeEnv = System.getenv("HARNESS_CLAUDE_MODE");
        String apiKey  = System.getenv("ANTHROPIC_API_KEY");

        boolean live = "live".equalsIgnoreCase(modeEnv)
                || (!"mock".equalsIgnoreCase(modeEnv)
                    && apiKey != null && !apiKey.isBlank());

        Backend backend = live
                ? new LiveBackend()
                : new MockBackend(mockResponder);

        return new ClaudeClient(systemPrompt, model, maxTokens, backend);
    }

    /** Always mock — for tests. */
    public static ClaudeClient mock(String systemPrompt,
                                    ScriptedResponder responder) {
        return new ClaudeClient(systemPrompt, DEFAULT_MODEL, 4096L,
                new MockBackend(responder));
    }

    // ------------------------------------------------------------------

    /**
     * Appends the user message to history, calls the backend, appends
     * the assistant reply, and returns the reply text.
     */
    public String send(String userMessage) {
        history.add("USER");
        history.add(userMessage);

        String reply = backend.call(systemPrompt, model, maxTokens,
                Collections.unmodifiableList(history));

        history.add("ASSISTANT");
        history.add(reply);
        return reply;
    }

    /** Clears conversation history without changing mode or model. */
    public void reset() { history.clear(); }

    /**
     * Returns a snapshot of history as alternating [role, content] strings.
     * The list size is always even: [USER, text, ASSISTANT, text, ...].
     */
    public List<String> getHistory() {
        return Collections.unmodifiableList(new ArrayList<>(history));
    }

    public String getMode() {
        return (backend instanceof LiveBackend) ? "live" : "mock";
    }

    // ------------------------------------------------------------------
    // Backends
    // ------------------------------------------------------------------

    private interface Backend {
        String call(String systemPrompt, String model, long maxTokens,
                    List<String> history);
    }

    private static final class LiveBackend implements Backend {

        private final AnthropicClient client = AnthropicOkHttpClient.fromEnv();

        @Override
        public String call(String systemPrompt, String model,
                           long maxTokens, List<String> history) {

            // Build MessageCreateParams by replaying history using the
            // SDK's addUserMessage / addAssistantMessage convenience methods.
            MessageCreateParams.Builder builder = MessageCreateParams.builder()
                    .system(systemPrompt)
                    .model(model)
                    .maxTokens(maxTokens);

            for (int i = 0; i < history.size(); i += 2) {
                String role    = history.get(i);
                String content = history.get(i + 1);
                if ("USER".equals(role)) {
                    builder.addUserMessage(content);
                } else {
                    builder.addAssistantMessage(content);
                }
            }

            Message message = client.messages().create(builder.build());
            return message.content().get(0).asText().text();
        }
    }

    private static final class MockBackend implements Backend {

        private final ScriptedResponder responder;

        MockBackend(ScriptedResponder responder) {
            this.responder = responder;
        }

        @Override
        public String call(String systemPrompt, String model,
                           long maxTokens, List<String> history) {
            return responder.apply(systemPrompt, history);
        }
    }
}
