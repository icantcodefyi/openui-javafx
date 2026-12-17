package dev.openuifx.api;

import javafx.scene.Node;

/**
 * Renders one OpenUI component type as a native JavaFX node.
 *
 * Streaming contract: the reconciler calls {@link #create} once per (type, key), then
 * {@link #update} on every later snapshot with the SAME node. update must patch the node in place
 * (set text, replace children via ctx.render) and must never steal focus, reset caret, scroll or
 * selection. Return false from update only if the node cannot be patched; it is then recreated.
 */
public interface FxComponent {
    Node create(UINode node, RenderContext ctx);

    /** Called when update declines a same-key replacement, while the old node is still attached. */
    default Node recreate(Node previous, UINode node, RenderContext ctx) {
        return create(node, ctx);
    }

    boolean update(Node existing, UINode node, RenderContext ctx);
}
