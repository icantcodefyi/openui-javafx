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
 * @param type  component name, such as {@code "Card"}
 * @param key   identity across frames, built from the statement name and the path from the
 *              root. The reconciler reuses a node while its type and key stay the same.
 * @param props evaluated arguments, in the library's positional order
 */
public record UINode(String type, String key, Props props) {}
