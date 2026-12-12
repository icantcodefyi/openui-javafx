package dev.openuifx.api;

import javafx.scene.Node;

/** Services the runtime gives every component while rendering. All calls happen on the FX thread. */
public interface RenderContext {
    /** Render (or reuse) a child node. Components must call this for every nested UINode. */
    Node render(UINode child);
    /** True while the answer is still streaming; interactive controls may show a pending state. */
    boolean isStreaming();
    /** Run an action plan; form state of the enclosing Form is attached automatically. */
    void dispatch(ActionRef action);
    /** Current value of a bound $state variable (or null). */
    Object read(Binding binding);
    /** Write a user edit back into $state; survives later streaming reparses. */
    void write(Binding binding, Object value);
    /** Form scope for fields: name of enclosing Form or null. */
    FormScope form();
    /** Theme tokens (colors, spacing) so components stay consistent. */
    Theme theme();
}
