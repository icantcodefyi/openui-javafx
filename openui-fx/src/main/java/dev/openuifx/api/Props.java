package dev.openuifx.api;

import java.util.List;
import java.util.Map;

/**
 * Read-only view of a component's evaluated arguments, by property name. Missing or
 * {@code null} arguments return {@code null}, or an empty list or map.
 *
 * <pre>{@code
 * Props props = node.props();
 * String label = props.string("label");
 * Double max = props.number("max");
 * for (UINode child : props.children("children")) box.getChildren().add(ctx.render(child));
 * }</pre>
 */
public interface Props {
    /**
     * Tells whether this call is still open at the end of a streaming reply, so later
     * arguments may still arrive.
     *
     * @return {@code true} while the closing parenthesis has not arrived
     */
    default boolean isOpenInput() { return false; }

    /**
     * Tells whether an argument was given.
     *
     * @param name property name
     * @return {@code true} if the argument is present
     */
    boolean has(String name);

    /**
     * Returns a string argument.
     *
     * @param name property name
     * @return the string, or {@code null}
     */
    String string(String name);

    /**
     * Returns a number argument.
     *
     * @param name property name
     * @return the number, or {@code null}
     */
    Double number(String name);

    /**
     * Returns a boolean argument.
     *
     * @param name property name
     * @return the boolean, or {@code null}
     */
    Boolean bool(String name);

    /**
     * Returns an argument as evaluated.
     *
     * @param name property name
     * @return a {@code String}, {@code Double}, {@code Boolean}, {@code List}, {@code Map},
     *         {@link UINode}, {@link ActionRef}, {@link Binding} or {@code null}
     */
    Object raw(String name);

    /**
     * Returns a list argument.
     *
     * @param name property name
     * @return the items, or an empty list
     */
    List<Object> list(String name);

    /**
     * Returns an object argument.
     *
     * @param name property name
     * @return the entries, or an empty map
     */
    Map<String, Object> map(String name);

    /**
     * Returns a single child component.
     *
     * @param name property name of the slot
     * @return the child, or {@code null}
     */
    UINode child(String name);

    /**
     * Returns the components in a children slot. Unresolved references are left out.
     *
     * @param name property name of the slot
     * @return the children, or an empty list
     */
    List<UINode> children(String name);

    /**
     * Returns what a slot shows when rendered as content, in order. Components come as in
     * {@link #children(String)}. Strings, numbers and booleans come as {@link UINode#TEXT} nodes,
     * nulls are left out and nested lists are flattened, as the language renders values in a
     * component position. Use it for slots a container draws, not for slots it reads as data.
     *
     * @param name property name of the slot
     * @return the nodes to render, or an empty list
     */
    default List<UINode> content(String name) { return children(name); }

    /**
     * Returns an action argument, such as {@code @ToAssistant("Hi")}.
     *
     * @param name property name
     * @return the action, or {@code null}
     */
    ActionRef action(String name);

    /**
     * Returns a {@code $variable} passed to a bindable property.
     *
     * @param name property name
     * @return the binding, or {@code null} if a literal or nothing was passed
     */
    Binding binding(String name);

    /**
     * Returns the property names in positional order.
     *
     * @return property names from the library schema
     */
    List<String> names();
}
