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
     * @param formState the state when the step ran. Inside a form it holds one entry, keyed by
     *                  the form name, that maps each field to {@code {value, componentType}}.
     *                  Outside a form it holds the page state: the {@code $variables}, such as
     *                  {@code {$name=Bob}}, and any unbound fields as {@code {value, componentType}}.
     *                  The same map as {@link ActionEvent#formState()}.
     */
    void onMessage(String message, Object context, Map<String, Object> formState);
}
