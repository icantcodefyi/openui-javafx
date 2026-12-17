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
    static Object unwrap(OpenUIValue value) { return new Converter(null).convert(value, ""); }

    static Map<String, Object> map(OpenUIObject value) {
        return new Converter(null).object(value, "");
    }

    /** Host-facing state: JSON data only, so components and actions held in state compare by value. */
    static Map<String, Object> data(OpenUIObject value) {
        var converter = new Converter(null);
        converter.data = true;
        return converter.object(value, "");
    }

    static UINode node(OpenUIElement e, String path, Library lib, OpenUIElement openCall) {
        String identity = identity(e);
        String key = path + (identity == null ? "" : "#" + identity);
        return new UINode(e.getTypeName(), key, new Properties(e, key, lib, openCall));
    }

    private static String identity(OpenUIElement element) {
        return element.getStatementId() != null ? element.getStatementId() : element.getComponentId();
    }

    /**
     * One conversion. The evaluator shares a single value for every use of a statement, so
     * n statements can describe 2^n occurrences. A subtree without elements converts the
     * same wherever it appears, so it is converted once and the result is shared. Elements
     * take their key from their path, so a subtree holding them is converted per occurrence,
     * up to {@link #BUDGET} containers; past that, its elements are left out.
     */
    static final class Converter {
        static final int BUDGET = 100_000;
        private final Library lib;
        private final OpenUIElement openCall;
        private final Map<OpenUIValue, Boolean> plain = new IdentityHashMap<>(2);
        private final Map<OpenUIValue, Object> shared = new IdentityHashMap<>(2);
        private int work;
        private boolean data;

        Converter(Library lib) { this(lib, null); }

        Converter(Library lib, OpenUIElement openCall) {
            this.lib = lib;
            this.openCall = openCall;
        }

        Object convert(OpenUIValue value, String path) {
            if (value == null || value.isNull()) return null;
            if (data && (value instanceof OpenUIElement || value instanceof OpenUIActionPlanValue))
                return convert(OpenUIValue.Companion.fromJson(value.toJson()), path);
            if (value instanceof OpenUIElement e) return node(e, path, lib, openCall);
            if (value instanceof ReactiveAssign b) return new Binding(b.getTarget());
            if (value instanceof OpenUIActionPlanValue a) return new Plan(a);
            if (value instanceof OpenUIObject || value instanceof OpenUIArray) {
                boolean independent = plain(value);
                if (independent) {
                    Object known = shared.get(value);
                    if (known != null) return known;
                } else if (++work > BUDGET) return null;
                Object result = value instanceof OpenUIObject o ? object(o, path) : array((OpenUIArray) value, path, independent);
                if (independent) shared.put(value, result);
                return result;
            }
            if (value instanceof OpenUIValue.Str s) return s.getValue();
            if (value instanceof OpenUIValue.Num n) return n.getValue();
            return value.boolOrNull();
        }

        Map<String, Object> object(OpenUIObject value, String path) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (String key : value.getKeys()) result.put(key, convert(value.get(key), path + "." + key));
            return Collections.unmodifiableMap(result);
        }

        private List<Object> array(OpenUIArray value, String path, boolean independent) {
            var items = new ArrayList<Object>(value.getItems().size());
            if (independent) {
                // A plain array cannot contribute a node key, even through nested values.
                for (OpenUIValue item : value.getItems()) items.add(convert(item, ""));
                return Collections.unmodifiableList(items);
            }
            var occurrences = new HashMap<String, Integer>(4);
            for (OpenUIValue item : value.getItems()) {
                // Unresolved siblings disappear from arrays. Use per-id occurrence numbers
                // for references, so a later insertion before a field cannot move its key.
                String index;
                if (item instanceof OpenUIElement child && identity(child) != null) {
                    index = "ref" + occurrences.merge(identity(child), 1, Integer::sum);
                } else index = Integer.toString(items.size());
                items.add(convert(item, path + "[" + index + "]"));
            }
            return Collections.unmodifiableList(items);
        }

        /** Whether no element is reachable, so the conversion does not depend on the path. */
        private boolean plain(OpenUIValue value) {
            if (value instanceof OpenUIElement) return false;
            if (!(value instanceof OpenUIObject) && !(value instanceof OpenUIArray)) return true;
            Boolean known = plain.get(value);
            if (known != null) return known;
            // Values are immutable and cannot reach themselves; treat one in progress as path-dependent.
            plain.put(value, false);
            boolean result = true;
            if (value instanceof OpenUIObject o) {
                for (String key : o.getKeys()) if (!plain(o.get(key))) { result = false; break; }
            } else {
                for (OpenUIValue item : ((OpenUIArray) value).getItems()) if (!plain(item)) { result = false; break; }
            }
            plain.put(value, result);
            return result;
        }
    }

    /** Convert slots lazily. Repeated references can form large shared subtrees. */
    static final class Properties implements Props {
        private final OpenUIElement element;
        private final String path;
        private final Library library;
        private final OpenUIElement openCall;
        private Map<String, Object> cache;

        Properties(OpenUIElement element, String path, Library library, OpenUIElement openCall) {
            this.openCall = openCall;
            this.element = element;
            this.path = path;
            this.library = library;
        }

        OpenUIElement element() { return element; }
        // A shared DAG may have exponentially many paths. On large inputs prefer
        // an ordinary update over an unbounded recursive equality check.
        private int comparisons;

        boolean sameInputs(Properties other) {
            comparisons = 64;
            return isOpenInput() == other.isOpenInput()
                    && same(element.getProps(), other.element.getProps(), other.openCall);
        }

        private boolean same(OpenUIValue a, OpenUIValue b, OpenUIElement nextOpen) {
            if (--comparisons < 0) return false;
            if (a instanceof OpenUIElement x) {
                return b instanceof OpenUIElement y && (x == openCall) == (y == nextOpen)
                        && x.getTypeName().equals(y.getTypeName())
                        && Objects.equals(identity(x), identity(y))
                        && same(x.getProps(), y.getProps(), nextOpen);
            }
            if (a instanceof OpenUIObject x) {
                if (!(b instanceof OpenUIObject y) || !x.getKeys().equals(y.getKeys())) return false;
                for (String key : x.getKeys()) if (!same(x.get(key), y.get(key), nextOpen)) return false;
                return true;
            }
            if (a instanceof OpenUIArray x) {
                if (!(b instanceof OpenUIArray y) || x.getItems().size() != y.getItems().size()) return false;
                for (int i = 0; i < x.getItems().size(); i++)
                    if (!same(x.getItems().get(i), y.getItems().get(i), nextOpen)) return false;
                return true;
            }
            return Objects.equals(a, b);
        }

        public boolean isOpenInput() { return element == openCall; }
        public boolean has(String name) { return element.getProps().get(name) != null; }
        public Object raw(String name) {
            // Most component reads are absent optional slots or immutable strings.
            // Neither needs a path, a conversion graph or a cache entry.
            var value = element.getProps().get(name);
            if (value == null || value.isNull()) return null;
            if (value instanceof OpenUIValue.Str s) return s.getValue();
            if (cache == null) cache = new HashMap<>(4);
            Object known = cache.get(name);
            if (known != null) return known;
            Object converted = new Converter(library, openCall).convert(value, path + "." + name);
            if (converted != null) cache.put(name, converted);
            return converted;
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
        @SuppressWarnings("unchecked")
        public List<UINode> children(String name) {
            List<?> children = list(name);
            for (Object child : children) {
                if (!(child instanceof UINode))
                    return children.stream().filter(UINode.class::isInstance).map(UINode.class::cast).toList();
            }
            // Converter arrays are immutable and every entry was checked above.
            return (List<UINode>) children;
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
