package dev.openuifx.api;

import java.util.Map;

/**
 * Receives the messages that {@code @ToAssistant} and follow-up suggestions send to the model.
 *
 * <pre>{@code
 * view.setAssistantListener((message, context, form) -> chat.send(message));
 * }</pre>
 */
@FunctionalInterface
public interface AssistantListener {
    /**
     * Called on the JavaFX application thread. Start the next model request asynchronously.
     *
     * @param message   the text to send
     * @param context   optional JSON-compatible context from the action, or {@code null}
     * @param formState values of the enclosing form, empty outside a form
     */
    void onMessage(String message, Object context, Map<String, Object> formState);
}
