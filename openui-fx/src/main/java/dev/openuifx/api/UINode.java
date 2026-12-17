package dev.openuifx.api;

/**
 * One evaluated component call, as a renderer receives it.
 *
 * <pre>{@code
 * public boolean update(Node existing, UINode node, RenderContext ctx) {
 *     String title = node.props().string("title");
 *     ...
 * }
 * }</pre>
 *
 * <p>{@link Props#content(String)} returns a string, number or boolean in a slot as a node of
 * type {@link #TEXT} whose {@code "text"} property holds the value as JavaScript would print it,
 * such as {@code "42"} or {@code "true"}. Render it with {@link RenderContext#render(UINode)}
 * like any other child; the view draws it as a label unless {@code "#text"} is registered.
 *
 * @param type  component name, such as {@code "Card"}, or {@link #TEXT}
 * @param key   identity across frames, built from the statement name and the path from the
 *              root. The reconciler reuses a node while its type and key stay the same.
 * @param props evaluated arguments, in the library's positional order
 */
public record UINode(String type, String key, Props props) {
    /** Type of a string, number or boolean shown as text in a content slot. No component can have this name. */
    public static final String TEXT = "#text";
}
