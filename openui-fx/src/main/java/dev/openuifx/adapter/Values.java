package dev.openuifx.adapter;

import com.openui.lang.*;
import dev.openuifx.api.*;

import java.util.*;

/** Boundary between the immutable language values and the component API. */
final class Values {
    static final OpenUIValue NIL = OpenUIValue.Companion.getNULL();
    static final OpenUIObject EMPTY = OpenUIObject.Companion.getEmpty();

    /**
     * An action plan and the frame whose {@link Safety} judged it. Equal plans compare equal across
     * frames. It prints as the plan's JSON, as {@code getState()} shows it, never as this record.
     */
    record Plan(OpenUIActionPlanValue value, Safety frame) implements ActionRef {
        public String describe() { return value.toJson(); }
        @Override public String toString() { return describe(); }
        @Override public boolean equals(Object other) { return other instanceof Plan p && value.equals(p.value); }
        @Override public int hashCode() { return value.hashCode(); }
    }

    /**
     * A legacy action object in an action prop: {@code {type: "open_url", url: ...}},
     * {@code {type: "continue_conversation", context: ...}} or {@code {type, params}}, the
     * {@code ActionExpression} shapes of prompt.md §2.3. As lang-core's v0.1 path reads them,
     * a missing type is continue_conversation and a top-level url or context joins the params.
     */
    record Legacy(String type, Map<String, Object> params) implements ActionRef {
        static final String DEFAULT = "continue_conversation";

        static Legacy of(Map<?, ?> object) {
            String type = object.get("type") instanceof String t && !t.isEmpty() ? t : DEFAULT;
            var params = new LinkedHashMap<String, Object>();
            if (object.get("params") instanceof Map<?, ?> given) given.forEach((k, v) -> params.put(String.valueOf(k), v));
            if (truthy(object.get("url"))) params.put("url", object.get("url"));
            if (truthy(object.get("context"))) params.put("context", object.get("context"));
            return new Legacy(type, Collections.unmodifiableMap(params));
        }

        /** JavaScript truthiness, as the reference tests these fields. */
        private static boolean truthy(Object value) {
            return value != null && !Boolean.FALSE.equals(value) && !"".equals(value)
                    && !(value instanceof Number n && (n.doubleValue() == 0 || Double.isNaN(n.doubleValue())));
        }

        /** The action object as JSON: its type, then the params it sends. */
        public String describe() {
            var object = new LinkedHashMap<String, Object>();
            object.put("type", type);
            object.put("params", params);
            return Session.json(object);
        }

        @Override public String toString() { return describe(); }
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

    static UINode node(OpenUIElement e, String path, Library lib, Safety safety) {
        String identity = identity(e);
        String key = path + (identity == null ? "" : "#" + identity);
        return new UINode(e.getTypeName(), key, new Properties(e, key, lib, safety));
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
        private final Safety safety;
        private final Map<OpenUIValue, Boolean> plain = new IdentityHashMap<>(2);
        private final Map<OpenUIValue, Object> shared = new IdentityHashMap<>(2);
        private int work;
        private boolean data;

        Converter(Library lib) { this(lib, Safety.NONE); }

        Converter(Library lib, Safety safety) {
            this.lib = lib;
            this.safety = safety;
        }

        Object convert(OpenUIValue value, String path) {
            if (value == null || value.isNull()) return null;
            if (data && (value instanceof OpenUIElement || value instanceof OpenUIActionPlanValue))
                return convert(OpenUIValue.Companion.fromJson(value.toJson()), path);
            if (value instanceof OpenUIElement e) return node(e, path, lib, safety);
            if (value instanceof ReactiveAssign b) return new Binding(b.getTarget());
            if (value instanceof OpenUIActionPlanValue a) return new Plan(a, safety);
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

    /** How the TypeScript renderer prints a primitive child: Number::toString and String(boolean). */
    static String text(Object value) {
        if (value instanceof String s) return s;
        if (value instanceof Double d) return dev.openuifx.OpenUIValues.text(d);
        if (value instanceof Boolean b) return b.toString();
        return null;
    }

    /** Props of a {@link UINode#TEXT} node: its printed value under {@code "text"}. */
    record TextProps(String text) implements Props {
        public boolean has(String name) { return "text".equals(name); }
        public String string(String name) { return has(name) ? text : null; }
        public Double number(String name) { return null; }
        public Boolean bool(String name) { return null; }
        public Object raw(String name) { return string(name); }
        public List<Object> list(String name) { return List.of(); }
        public Map<String, Object> map(String name) { return Map.of(); }
        public UINode child(String name) { return null; }
        public List<UINode> children(String name) { return List.of(); }
        public ActionRef action(String name) { return null; }
        public Binding binding(String name) { return null; }
        public List<String> names() { return List.of("text"); }
    }

    /** Props of a notice for an unknown component, which has none. */
    record NoticeProps(String name) implements Props {
        public boolean has(String name) { return false; }
        public String string(String name) { return null; }
        public Double number(String name) { return null; }
        public Boolean bool(String name) { return null; }
        public Object raw(String name) { return null; }
        public List<Object> list(String name) { return List.of(); }
        public Map<String, Object> map(String name) { return Map.of(); }
        public UINode child(String name) { return null; }
        public List<UINode> children(String name) { return List.of(); }
        public ActionRef action(String name) { return null; }
        public Binding binding(String name) { return null; }
        public List<String> names() { return List.of(); }
    }

    /** Convert slots lazily. Repeated references can form large shared subtrees. */
    static final class Properties implements Props {
        private final OpenUIElement element;
        private final String path;
        private final Library library;
        private final Safety safety;
        private Map<String, Object> cache;

        Properties(OpenUIElement element, String path, Library library, Safety safety) {
            this.safety = safety;
            this.element = element;
            this.path = path;
            this.library = library;
        }

        OpenUIElement element() { return element; }
        /** Verdicts of the frame that evaluated this element. */
        Safety safety() { return safety; }
        // A shared DAG may have exponentially many paths. On large inputs prefer
        // an ordinary update over an unbounded recursive equality check.
        private int comparisons;

        /**
         * Same evaluated props, and the same verdicts on unfinished strings and actions. A value
         * can be equal to the previous frame's yet no longer safe to act on, such as a complete
         * URL whose closing quote was removed.
         */
        boolean sameInputs(Properties other) {
            comparisons = 64;
            Safety next = other.safety;
            boolean judged = !safety.clean() || !next.clean();
            return isOpenInput() == other.isOpenInput()
                    && safety.notices(element).equals(next.notices(other.element))
                    && (!judged || safety.missingAction(element) == next.missingAction(other.element))
                    && same(element.getProps(), other.element.getProps(), next, judged);
        }

        private boolean same(OpenUIValue a, OpenUIValue b, Safety next, boolean judged) {
            if (--comparisons < 0) return false;
            if (a instanceof OpenUIElement x) {
                return b instanceof OpenUIElement y && (x == safety.openInput) == (y == next.openInput)
                        && safety.notices(x).equals(next.notices(y))
                        && x.getTypeName().equals(y.getTypeName())
                        && Objects.equals(identity(x), identity(y))
                        && (!judged || safety.missingAction(x) == next.missingAction(y))
                        && same(x.getProps(), y.getProps(), next, judged);
            }
            if (a instanceof OpenUIObject x) {
                if (!(b instanceof OpenUIObject y) || !x.getKeys().equals(y.getKeys())) return false;
                for (String key : x.getKeys()) if (!same(x.get(key), y.get(key), next, judged)) return false;
                return true;
            }
            if (a instanceof OpenUIArray x) {
                if (!(b instanceof OpenUIArray y) || x.getItems().size() != y.getItems().size()) return false;
                for (int i = 0; i < x.getItems().size(); i++)
                    if (!same(x.getItems().get(i), y.getItems().get(i), next, judged)) return false;
                return true;
            }
            if (!Objects.equals(a, b)) return false;
            if (!judged) return true;
            if (a instanceof OpenUIActionPlanValue x)
                return safety.unsafe(x) == next.unsafe((OpenUIActionPlanValue) b);
            if (a instanceof OpenUIValue.Str x)
                return safety.truncated(x.getValue()) == next.truncated(((OpenUIValue.Str) b).getValue());
            return true;
        }

        /** Whether an action reachable from these props cannot run in their frame. */
        boolean reachesUnsafe() { return safety.reachesUnsafe(element); }

        /** Whether {@code value} is the very string one of these props holds. */
        boolean holds(String value) {
            var props = element.getProps();
            for (String key : props.getKeys())
                if (props.get(key) instanceof OpenUIValue.Str s && s.getValue() == value) return true;
            return false;
        }

        public boolean isOpenInput() { return safety.openInput != null && element == safety.openInput; }
        public boolean has(String name) { return element.getProps().get(name) != null; }
        public Object raw(String name) {
            // Most component reads are absent optional slots or immutable strings.
            // Neither needs a path, a conversion graph or a cache entry.
            var value = element.getProps().get(name);
            var notices = safety.notices(element);
            if (!notices.isEmpty() && (value == null || value instanceof OpenUIArray || value.isNull())
                    && notices.stream().anyMatch(notice -> notice.slot().equals(name))) {
                if (cache == null) cache = new HashMap<>(4);
                return cache.computeIfAbsent(name, slot -> withNotices(value, slot, notices));
            }
            if (value == null || value.isNull()) return null;
            if (value instanceof OpenUIValue.Str s) return s.getValue();
            if (cache == null) cache = new HashMap<>(4);
            Object known = cache.get(name);
            if (known != null) return known;
            Object converted = new Converter(library, safety).convert(value, path + "." + name);
            if (converted != null) cache.put(name, converted);
            return converted;
        }
        /** The slot's items with a notice node in the place of each unknown call it held. */
        private Object withNotices(OpenUIValue value, String slot, List<UnknownSlots.Notice> notices) {
            List<?> items = value instanceof OpenUIArray
                    && new Converter(library, safety).convert(value, path + "." + slot) instanceof List<?> list ? list : List.of();
            var out = new ArrayList<Object>(items.size() + 1);
            int at = 0;
            for (var notice : notices) {
                if (!notice.slot().equals(slot)) continue;
                while (at < notice.index() && at < items.size()) out.add(items.get(at++));
                out.add(new UINode(notice.name(), path + "." + slot + "[unknown]#" + notice.id(), new NoticeProps(notice.name())));
            }
            while (at < items.size()) out.add(items.get(at++));
            return Collections.unmodifiableList(out);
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

        @Override
        @SuppressWarnings("unchecked")
        public List<UINode> content(String name) {
            List<?> children = list(name);
            for (Object child : children) {
                if (!(child instanceof UINode)) {
                    var nodes = new ArrayList<UINode>(children.size());
                    flatten(children, path + "." + name, nodes);
                    return Collections.unmodifiableList(nodes);
                }
            }
            return (List<UINode>) children;
        }

        /**
         * §3.2: in a component position null renders nothing and other primitives render as text.
         * The key is the index, so a value that grows while streaming keeps its node.
         */
        private static void flatten(List<?> entries, String path, List<UINode> out) {
            for (int i = 0; i < entries.size(); i++) {
                Object entry = entries.get(i);
                if (entry instanceof UINode node) out.add(node);
                else if (entry instanceof List<?> nested) flatten(nested, path + "[" + i + "]", out);
                else {
                    String text = text(entry);
                    if (text != null) out.add(new UINode(UINode.TEXT, path + "[" + i + "]", new TextProps(text)));
                }
            }
        }
        public ActionRef action(String name) {
            Object value = raw(name);
            return value instanceof ActionRef a ? a : value instanceof Map<?, ?> object ? Legacy.of(object) : null;
        }
        public Binding binding(String name) { return raw(name) instanceof Binding b ? b : null; }
        public List<String> names() {
            var params = library == null ? null : library.componentParams(element.getTypeName());
            return params == null ? element.getProps().getKeys() : params.stream().map(ParamDef::getName).toList();
        }
        ReactiveAssign assignment(Binding binding) {
            for (String name : element.getProps().getKeys()) {
                if (element.getProps().get(name) instanceof ReactiveAssign a && binding.equals(binding(name))) return a;
            }
            return null;
        }
    }
}
