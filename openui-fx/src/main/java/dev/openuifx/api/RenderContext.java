package dev.openuifx.api;

import javafx.scene.Node;

import java.net.URI;

/** Services the runtime gives every component while rendering. All calls happen on the FX thread. */
public interface RenderContext {
    /** Render (or reuse) a child node. Components must call this for every nested UINode. */
    Node render(UINode child);
    /** True while the answer is still streaming; interactive controls may show a pending state. */
    boolean isStreaming();
    /**
     * True when the program ended inside the string that produced {@code value}, so the
     * value is cut short. A truncated URL must not be requested.
     */
    default boolean isTruncated(String value) {
        return false;
    }
    /** Run an action plan; form state of the enclosing Form is attached automatically. */
    void dispatch(ActionRef action);
    /** Send a plain user message, with the same form and streaming rules as @ToAssistant. */
    default void sendMessage(String text) {}
    /** Open an external URL through the host URL policy (same path as @OpenUrl). */
    default void openUrl(String url) {}
    /** Returns true when the host URL policy allows opening {@code url} (default: http/https with host). */
    default boolean allowsUrl(String url) {
        return isDefaultWebUrl(url);
    }
    /** Current value of a bound $state variable (or null). */
    Object read(Binding binding);
    /** Write a user edit back into $state; survives later streaming reparses. */
    void write(Binding binding, Object value);
    /** Form scope for fields: name of enclosing Form or null. */
    FormScope form();
    /** Theme tokens (colors, spacing) so components stay consistent. */
    Theme theme();

    private static boolean isDefaultWebUrl(String text) {
        if (text == null || text.isBlank()) return false;
        try {
            URI uri = URI.create(text.trim());
            return uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
