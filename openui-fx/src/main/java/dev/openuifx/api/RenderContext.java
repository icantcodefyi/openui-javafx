package dev.openuifx.api;

import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.control.TextInputControl;

import java.net.URI;
import java.util.function.UnaryOperator;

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
    /** A user edit awaiting a complete field name or value binding. */
    record Draft(Object value, boolean commit) {}
    default void deferEdit(String field, boolean provisional, Object value) {
        if (form() != null) form().setValue(field, value);
    }
    default Draft resolveEdit(String field, Binding binding, boolean provisional,
                              UnaryOperator<Object> resolve) { return null; }

    /** Bubbles through containing panels when a field is edited, even without keyboard focus. */
    EventType<Event> FIELD_EDIT = new EventType<>("OPENUI_FIELD_EDIT");

    /** Keep an editor's selection across panel remounts without retaining the editor. */
    default void trackSelection(TextInputControl editor, String part) {}

    /** Revision of the last explicit host state update, excluding parser and control writes. */
    default long hostRevision() { return 0; }
    /** Order a local edit relative to queued host submissions. */
    default long nextEditSequence() { return hostRevision(); }
    /** The stream ends inside a token that may still extend this field name or binding. */
    default boolean isProvisional(String token) { return false; }
    /** Matching host-supplied completion of a partial binding, if available, for display only. */
    default Binding hostTarget(Binding prefix, String field) { return prefix; }
    /** Run an action plan; form state of the enclosing Form is attached automatically. */
    void dispatch(ActionRef action);
    /**
     * Run a card block's action for one of its items, as upstream does on a card click. Each
     * {@code @ToAssistant} step gets "Selected item: {json}" added to its context, and
     * {@code label} names the item if the plan has no message of its own.
     */
    default void dispatch(ActionRef action, String label, java.util.Map<String, Object> item) { dispatch(action); }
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
