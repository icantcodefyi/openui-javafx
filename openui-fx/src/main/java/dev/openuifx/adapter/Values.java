package dev.openuifx.adapter;

import com.openui.lang.*;
import dev.openuifx.api.*;

import java.util.*;

/** Boundary between the immutable language values and the component API. */
final class Values {
    static final OpenUIValue NIL = OpenUIValue.Companion.getNULL();
    static final OpenUIObject EMPTY = OpenUIObject.Companion.getEmpty();

    record Plan(OpenUIActionPlanValue value) implements ActionRef {
        public String describe() { return value.toString(); }
    }

    static OpenUIValue of(Object value) { return OpenUIValue.Companion.from(value); }
    static Object unwrap(OpenUIValue value) { return convert(value, "", null); }

    static Map<String, Object> map(OpenUIObject value) {
        return object(value, "", null);
    }

    private static Map<String, Object> object(OpenUIObject value, String path, Library lib) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : value.getKeys()) result.put(key, convert(value.get(key), path + "." + key, lib));
        return Collections.unmodifiableMap(result);
    }

    static UINode node(OpenUIElement e, String path, Library lib) {
        String identity = identity(e);
        String key = path + (identity == null ? "" : "#" + identity);
        return new UINode(e.getTypeName(), key, new Properties(e, key, lib));
    }

    private static String identity(OpenUIElement element) {
        return element.getStatementId() != null ? element.getStatementId() : element.getComponentId();
    }

    private static Object convert(OpenUIValue value, String path, Library lib) {
        if (value == null || value.isNull()) return null;
        if (value instanceof OpenUIElement e) return node(e, path, lib);
        if (value instanceof ReactiveAssign b) return new Binding(b.getTarget());
        if (value instanceof OpenUIActionPlanValue a) return new Plan(a);
        if (value instanceof OpenUIObject o) return object(o, path, lib);
        if (value instanceof OpenUIArray a) {
            var items = new ArrayList<>();
            var occurrences = new HashMap<String, Integer>();
            for (OpenUIValue item : a.getItems()) {
                // Unresolved siblings disappear from arrays. Use per-id occurrence numbers
                // for references, so a later insertion before a field cannot move its key.
                String index = Integer.toString(items.size());
                if (item instanceof OpenUIElement child && identity(child) != null) {
                    index = "ref" + occurrences.merge(identity(child), 1, Integer::sum);
                }
                items.add(convert(item, path + "[" + index + "]", lib));
            }
            return Collections.unmodifiableList(items);
        }
        if (value instanceof OpenUIValue.Str s) return s.getValue();
        if (value instanceof OpenUIValue.Num n) return n.getValue();
        return value.boolOrNull();
    }

    /** Convert slots lazily. Repeated references can form large shared subtrees. */
    static final class Properties implements Props {
        private final OpenUIElement element;
        private final String path;
        private final Library library;
        private final Map<String, Object> cache = new HashMap<>();

        Properties(OpenUIElement element, String path, Library library) {
            this.element = element;
            this.path = path;
            this.library = library;
        }

        public boolean has(String name) { return element.getProps().get(name) != null; }
        public Object raw(String name) {
            return cache.computeIfAbsent(name, k -> convert(element.getProps().get(k), path + "." + k, library));
        }
        public String string(String name) { return raw(name) instanceof String s ? s : null; }
        public Double number(String name) { return raw(name) instanceof Double n ? n : null; }
        public Boolean bool(String name) { return raw(name) instanceof Boolean b ? b : null; }
        @SuppressWarnings("unchecked")
        public List<Object> list(String name) { return raw(name) instanceof List<?> l ? (List<Object>) l : List.of(); }
        @SuppressWarnings("unchecked")
        public Map<String, Object> map(String name) {
            return raw(name) instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        }
        public UINode child(String name) { return raw(name) instanceof UINode n ? n : null; }
        public List<UINode> children(String name) {
            return list(name).stream().filter(UINode.class::isInstance).map(UINode.class::cast).toList();
        }
        public ActionRef action(String name) { return raw(name) instanceof ActionRef a ? a : null; }
        public Binding binding(String name) { return raw(name) instanceof Binding b ? b : null; }
        public List<String> names() {
            return library == null ? element.getProps().getKeys()
                    : library.componentParams(element.getTypeName()).stream().map(ParamDef::getName).toList();
        }
        ReactiveAssign assignment(Binding binding) {
            for (String name : element.getProps().getKeys()) {
                if (element.getProps().get(name) instanceof ReactiveAssign a && binding.equals(binding(name))) return a;
            }
            return null;
        }
    }
}
