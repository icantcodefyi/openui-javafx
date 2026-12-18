package dev.openuifx.api;

import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.control.TextInputControl;

import java.net.URI;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Services the view gives a renderer for one node. Use it on the JavaFX application thread,
 * during {@code create} or {@code update}, or later from the node's event handlers.
 *
 * <p>Reads through the context are recorded. A node whose arguments and recorded reads have
 * not changed is skipped on the next frame.
 *
 * <pre>{@code
 * public boolean update(Node existing, UINode node, RenderContext ctx) {
 *     if (!(existing instanceof VBox box)) return false;
 *     box.getChildren().setAll(node.props().children("children").stream().map(ctx::render).toList());
 *     box.setStyle("-fx-border-color: " + ctx.theme().border());
 *     return true;
 * }
 * }</pre>
 */
public interface RenderContext {
    /**
     * Renders a nested component, reusing its node when possible. Call it for every child.
     *
     * @param child the nested component
     * @return its JavaFX node
     */
    Node render(UINode child);

    /**
     * Asks for a frame that visits this node again, after a change only the component knows
     * about, such as a dialog the user closed. Call it from an event handler. The next visit
     * calls {@code update} even when no argument changed.
     */
    default void requestRender() {}

    /**
     * Tells whether the reply is still streaming. Interactive controls may show a pending state.
     *
     * @return {@code true} until the host calls {@code finish}
     */
    boolean isStreaming();

    /**
     * Tells whether the reply ended inside the string that produced {@code value}, so the
     * value is cut short. Do not request a truncated URL.
     *
     * @param value a string argument of this node
     * @return {@code true} if the string is still open
     */
    default boolean isTruncated(String value) {
        return false;
    }

    /**
     * Tells whether a string argument of this node can no longer change, so the component can act
     * on it now, such as requesting an image. While the reply streams, a string is settled once the
     * stream has gone past the end of its value: its closing quote and the token after it have
     * arrived, so no {@code +} can extend it, and it does not wait on a statement still arriving.
     * After the stream it is settled unless it is {@linkplain #isTruncated truncated}. The node is
     * visited again on later frames while the answer is {@code false}.
     *
     * @param value a string argument of this node, at any depth
     * @return {@code true} if no later text can change it
     */
    default boolean isSettled(String value) {
        return value != null && !isStreaming() && !isTruncated(value);
    }
    /**
     * A user edit waiting for a complete field name or binding.
     *
     * @param value  the edited value
     * @param commit {@code true} if the edit should now be written to state
     */
    record Draft(Object value, boolean commit) {}

    /**
     * Holds a user edit while the field name or binding is still streaming.
     *
     * @param field       field name as known so far
     * @param provisional {@code true} if the name or binding may still change
     * @param value       the edited value
     */
    default void deferEdit(String field, boolean provisional, Object value) {
        if (form() != null) form().setValue(field, value);
    }
    /**
     * Returns a held edit for this field, once its name or binding allows.
     *
     * @param field       field name
     * @param binding     the value binding, or {@code null}
     * @param provisional {@code true} if the name or binding may still change
     * @param resolve     maps a stored value to the control's current choices
     * @return the held edit, or {@code null}
     */
    default Draft resolveEdit(String field, Binding binding, boolean provisional,
                              UnaryOperator<Object> resolve) { return null; }

    /** Bubbles through containing panels when a field is edited, even without keyboard focus. */
    EventType<Event> FIELD_EDIT = new EventType<>("OPENUI_FIELD_EDIT");

    /**
     * Keeps an editor's selection when a tab or accordion remounts its panel.
     *
     * @param editor the text control
     * @param part   distinguishes several editors in one component
     */
    default void trackSelection(TextInputControl editor, String part) {}

    /**
     * While streaming, returns the entries of the children slot {@code slot} of {@code node} that wait
     * on statements the stream has not defined yet, in source order. Empty unless the host opted in with
     * {@code OpenUIView.setHoldPendingSlots(true)}, and always empty after the stream finishes. Spec §4
     * rule 5 leaves unresolved entries out without a hole or skeleton, so use this only to hold space
     * the host asked for.
     *
     * @param node the container node
     * @param slot the children slot name
     * @return the waiting entries, possibly empty
     */
    default List<PendingSlot> pendingSlots(UINode node, String slot) {
        return List.of();
    }

    /**
     * Returns the 1-based position of the node being rendered among the nodes of the evaluated tree
     * whose component type {@code types} accepts, in document order. Numbering a custom component shows,
     * such as figure numbers, then depends only on the tree, not on the order statements arrived in. The node renders again when
     * its position changes. Pass the same predicate instance on every frame.
     *
     * @param types accepts the component types to count
     * @return the position, or 0 when {@code types} does not accept this node's type
     */
    default int position(Predicate<String> types) { return 0; }

    /**
     * Returns the revision of the last {@code setState} from the host. Parser and control
     * writes do not change it.
     *
     * @return a revision number
     */
    default long hostRevision() { return 0; }

    /**
     * Orders a local edit relative to queued host updates.
     *
     * @return a sequence number
     */
    default long nextEditSequence() { return hostRevision(); }

    /**
     * Tells whether the stream ends inside {@code token}, so a field name or {@code $variable}
     * may still grow, as {@code $st} may become {@code $stars}. Check {@link #isStreaming()}
     * first. The node is visited again whenever the answer changes.
     *
     * @param token a field name or binding name from this node's arguments
     * @return {@code true} while the token may still change
     */
    default boolean isProvisional(String token) { return false; }

    /**
     * Returns the full binding the host already restored for a partial one, for display only.
     *
     * @param prefix the partial binding
     * @param field  the field name
     * @return the matching binding, or {@code prefix}
     */
    default Binding hostTarget(Binding prefix, String field) { return prefix; }

    /**
     * Runs an action. The enclosing form's state is attached. Built-in controls call it only
     * after streaming ends.
     *
     * @param action the action from {@link Props#action(String)}
     */
    void dispatch(ActionRef action);

    /**
     * Runs a card block's action for one of its items, as upstream does on a card click. Each
     * {@code @ToAssistant} step gets "Selected item: {json}" added to its context, and
     * {@code label} names the item if the plan has no message of its own. The action passes the
     * same safety checks as {@link #dispatch(ActionRef)}. The default ignores the item.
     *
     * @param action the action from {@link Props#action(String)}, or null to send {@code label}
     * @param label  the item's name, sent when there is no action
     * @param item   the item's fields, added to each message's context, or null
     */
    default void dispatch(ActionRef action, String label, java.util.Map<String, Object> item) { dispatch(action); }

    /**
     * Sends a plain user message, with the same form and streaming rules as {@code @ToAssistant}.
     *
     * @param text the message
     */
    default void sendMessage(String text) {}

    /**
     * Opens a URL through the host's URL policy, as {@code @OpenUrl} does.
     *
     * @param url the address
     */
    default void openUrl(String url) {}

    /**
     * Tells whether the host's URL policy allows a URL. The default allows http and https
     * addresses with a host.
     *
     * @param url the address
     * @return {@code true} if it may be opened
     */
    default boolean allowsUrl(String url) {
        return isDefaultWebUrl(url);
    }

    /**
     * Reads a {@code $variable}. The node re-renders when it changes.
     *
     * @param binding the binding from {@link Props#binding(String)}
     * @return the current JSON-compatible value, or {@code null}
     */
    Object read(Binding binding);

    /**
     * Writes a user edit to a {@code $variable}. The edit survives later reparses of the same reply.
     *
     * @param binding the binding from {@link Props#binding(String)}
     * @param value   a JSON-compatible value
     */
    void write(Binding binding, Object value);

    /**
     * Returns the field scope of the enclosing form, or of the page outside a form.
     *
     * @return the scope, never {@code null} during rendering
     */
    FormScope form();

    /**
     * Returns the view's theme. A theme change re-renders every node.
     *
     * @return the current theme
     */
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
