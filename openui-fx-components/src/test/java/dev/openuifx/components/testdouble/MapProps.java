package dev.openuifx.components.testdouble;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.Props;
import dev.openuifx.api.UINode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal map-backed Props test double for exercising components before core lands. */
public final class MapProps implements Props {

    private final Map<String, Object> entries = new LinkedHashMap<>();

    public MapProps() {}

    public MapProps(Map<String, Object> initial) {
        if (initial != null) entries.putAll(initial);
    }

    public static MapProps of(Object... keyValues) {
        MapProps p = new MapProps();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            p.entries.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return p;
    }

    public MapProps put(String key, Object value) {
        entries.put(key, value);
        return this;
    }

    @Override public boolean has(String name) { return entries.containsKey(name) && entries.get(name) != null; }

    @Override public String string(String name) {
        Object v = entries.get(name);
        return v instanceof String s ? s : null;
    }

    @Override public Double number(String name) {
        Object v = entries.get(name);
        return v instanceof Number n ? n.doubleValue() : null;
    }

    @Override public Boolean bool(String name) {
        Object v = entries.get(name);
        return v instanceof Boolean b ? b : null;
    }

    @Override public Object raw(String name) { return entries.get(name); }

    @Override
    @SuppressWarnings("unchecked")
    public List<Object> list(String name) {
        Object v = entries.get(name);
        if (v instanceof List<?> l) return (List<Object>) l;
        return List.of();
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> map(String name) {
        Object v = entries.get(name);
        if (v instanceof Map<?, ?> m) return (Map<String, Object>) m;
        return Map.of();
    }

    @Override public UINode child(String name) {
        Object v = entries.get(name);
        return v instanceof UINode u ? u : null;
    }

    @Override public List<UINode> children(String name) {
        Object v = entries.get(name);
        if (!(v instanceof List<?> l)) return List.of();
        List<UINode> out = new ArrayList<>();
        for (Object o : l) {
            if (o instanceof UINode u) out.add(u);
        }
        return out;
    }

    @Override public ActionRef action(String name) {
        Object v = entries.get(name);
        return v instanceof ActionRef a ? a : null;
    }

    @Override public Binding binding(String name) {
        Object v = entries.get(name);
        return v instanceof Binding b ? b : null;
    }

    @Override public List<String> names() { return List.copyOf(entries.keySet()); }
}
