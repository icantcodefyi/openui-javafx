package dev.openuifx.api;

import javafx.scene.Node;

/**
 * Renders one OpenUI component type as a native JavaFX node.
 *
 * <p>The reconciler calls {@link #create} once for each key, then {@link #update} on the same
 * node whenever its inputs change. When nothing it depends on changed, the node is skipped.
 * Updates patch the node in place: set text, restyle, and render children with
 * {@link RenderContext#render(UINode)}. They must never steal focus or reset the caret,
 * scroll position or selection. Return {@code false} from {@code update} only when the node
 * cannot be patched; it is then recreated.
 *
 * <pre>{@code
 * registry.register("TextContent", new FxComponent() {
 *     public Node create(UINode node, RenderContext ctx) {
 *         Label label = new Label();
 *         update(label, node, ctx);
 *         return label;
 *     }
 *
 *     public boolean update(Node existing, UINode node, RenderContext ctx) {
 *         if (!(existing instanceof Label label)) return false;
 *         label.setText(node.props().string("text"));
 *         return true;
 *     }
 * });
 * }</pre>
 *
 * <p>{@code update} defaults to {@code false}, so a renderer that only builds nodes can be a lambda.
 * The node is then created again whenever its inputs change:
 *
 * <pre>{@code
 * registry.register("Badge", (node, ctx) -> new Label(node.props().string("text")));
 * }</pre>
 *
 * <p>There is no dispose step. A renderer that starts timers or listens to outside objects
 * stops them when the node's {@code sceneProperty()} becomes {@code null}. See
 * {@code docs/custom-components.md} for a complete example.
 */
@FunctionalInterface
public interface FxComponent {
    /**
     * The node property the reconciler sets on every node it creates or updates, to a value that
     * differs from the one before. A node that keeps its value was skipped, along with its whole
     * subtree, so a container can reuse what it learned about the node, such as whether anything
     * in it takes focus.
     */
    String RENDERED = "openui.rendered";

    /**
     * Creates the node for a component that appears for the first time.
     *
     * @param node the evaluated component
     * @param ctx  render services for this node
     * @return a new JavaFX node, never {@code null}
     */
    Node create(UINode node, RenderContext ctx);

    /**
     * Replaces a node after {@link #update} declined, while the old node is still attached.
     *
     * @param previous the node being replaced
     * @param node     the evaluated component
     * @param ctx      render services for this node
     * @return the replacement node
     */
    default Node recreate(Node previous, UINode node, RenderContext ctx) {
        return create(node, ctx);
    }

    /**
     * Observes a frame in which the node needed no update, for example to count reuse in tests.
     *
     * @param existing the mounted node
     * @param node     the evaluated component
     */
    default void skipped(Node existing, UINode node) {}

    /**
     * Patches a mounted node with new inputs. The default patches nothing and returns
     * {@code false}, so the reconciler calls {@link #recreate} and swaps in a new node. Override it
     * to keep focus, caret and scroll position while arguments stream in.
     *
     * @param existing the node this renderer created for the same key
     * @param node     the evaluated component
     * @param ctx      render services for this node
     * @return {@code true} if {@code existing} now shows {@code node}, {@code false} to recreate it
     */
    default boolean update(Node existing, UINode node, RenderContext ctx) {
        return false;
    }
}
