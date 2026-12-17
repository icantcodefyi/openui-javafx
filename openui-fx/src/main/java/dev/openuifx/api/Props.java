package dev.openuifx.api;

import java.util.List;
import java.util.Map;

/** Read-only view of a component's evaluated props. Missing or null props return null / empty. */
public interface Props {
    /** Whether this Input call is still open at the streaming tail. */
    default boolean isOpenInput() { return false; }
    boolean has(String name);
    String string(String name);
    Double number(String name);
    Boolean bool(String name);
    /** Raw evaluated value: String, Double, Boolean, List, Map, UINode, ActionRef, Binding or null. */
    Object raw(String name);
    List<Object> list(String name);
    Map<String, Object> map(String name);
    /** A single child component slot. */
    UINode child(String name);
    /** A children slot (arrays of components); unresolved entries are already dropped. */
    List<UINode> children(String name);
    ActionRef action(String name);
    Binding binding(String name);
    /** Prop names in positional (schema) order. */
    List<String> names();
}
