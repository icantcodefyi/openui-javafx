package dev.openuifx.adapter;

import java.util.*;

/**
 * One step of a streaming fuzz trace. Targets are indexes into the live controls of a kind,
 * taken modulo their count when the step runs, so a trace stays valid while it shrinks.
 * Each static factory doubles as the syntax of a printed repro.
 */
sealed interface FuzzStep {
    String java();

    /** Text delta for {@code OpenUIView.push}. */
    record Push(String text) implements FuzzStep {
        public String java() { return "push(" + quote(text) + ")"; }
    }
    /** Apply queued input, then check every invariant. */
    record Flush() implements FuzzStep {
        public String java() { return "flush()"; }
    }
    record Finish() implements FuzzStep {
        public String java() { return "finish()"; }
    }
    /** Edit a text control: 0 replaces all, 1 appends, 2 inserts at {@code at}, 3 replaces the selection. */
    record Type(int target, int mode, int at, String text) implements FuzzStep {
        public String java() { return "type(" + target + ", " + mode + ", " + at + ", " + quote(text) + ")"; }
    }
    record Select(int target, int from, int to) implements FuzzStep {
        public String java() { return "select(" + target + ", " + from + ", " + to + ")"; }
    }
    record Focus(int target) implements FuzzStep {
        public String java() { return "focus(" + target + ")"; }
    }
    /** Fire a button. With {@code focus} the button takes focus first, like a mouse press. */
    record Click(int target, boolean focus) implements FuzzStep {
        public String java() { return "click(" + target + ", " + focus + ")"; }
    }
    record Tab(int target, boolean focus) implements FuzzStep {
        public String java() { return "tab(" + target + ", " + focus + ")"; }
    }
    /** Accordion or SectionBlock header. */
    record Expand(int target, boolean focus) implements FuzzStep {
        public String java() { return "expand(" + target + ", " + focus + ")"; }
    }
    /** Checkbox, switch, radio button, chip or option card. */
    record Toggle(int target) implements FuzzStep {
        public String java() { return "toggle(" + target + ")"; }
    }
    record Choose(int target, int option) implements FuzzStep {
        public String java() { return "choose(" + target + ", " + option + ")"; }
    }
    record Slide(int target, double fraction) implements FuzzStep {
        public String java() { return "slide(" + target + ", " + fraction + ")"; }
    }
    record Pick(int target, int day) implements FuzzStep {
        public String java() { return "pick(" + target + ", " + day + ")"; }
    }
    /**
     * Host {@code setState}. With {@code values} null, keys of the current state are chosen by
     * {@code mask} and given new values of the same shape from {@code seed}.
     */
    record SetState(long mask, long seed, Map<String, Object> values) implements FuzzStep {
        public String java() {
            return values == null ? "setState(" + mask + "L, " + seed + "L)" : "setState(" + literal(values) + ")";
        }
    }
    record Theme(boolean dark) implements FuzzStep {
        public String java() { return "theme(" + dark + ")"; }
    }
    record Patch(String text) implements FuzzStep {
        public String java() { return "patch(" + quote(text) + ")"; }
    }

    static FuzzStep push(String text) { return new Push(text); }
    static FuzzStep flush() { return new Flush(); }
    static FuzzStep finish() { return new Finish(); }
    static FuzzStep type(int target, int mode, int at, String text) { return new Type(target, mode, at, text); }
    static FuzzStep select(int target, int from, int to) { return new Select(target, from, to); }
    static FuzzStep focus(int target) { return new Focus(target); }
    static FuzzStep click(int target, boolean focus) { return new Click(target, focus); }
    static FuzzStep tab(int target, boolean focus) { return new Tab(target, focus); }
    static FuzzStep expand(int target, boolean focus) { return new Expand(target, focus); }
    static FuzzStep toggle(int target) { return new Toggle(target); }
    static FuzzStep choose(int target, int option) { return new Choose(target, option); }
    static FuzzStep slide(int target, double fraction) { return new Slide(target, fraction); }
    static FuzzStep pick(int target, int day) { return new Pick(target, day); }
    static FuzzStep setState(long mask, long seed) { return new SetState(mask, seed, null); }
    static FuzzStep setState(Map<String, Object> values) { return new SetState(0, 0, values); }
    static FuzzStep theme(boolean dark) { return new Theme(dark); }
    static FuzzStep patch(String text) { return new Patch(text); }

    /** Insertion-ordered map literal for repros, e.g. {@code map("$a", 1, "b", map())}. */
    static Map<String, Object> map(Object... pairs) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }

    static String quote(String text) {
        var out = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20 || c > 0x7e) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }

    static String literal(Object value) {
        if (value == null) return "null";
        if (value instanceof String s) return quote(s);
        if (value instanceof Double d) return d + "d";
        if (value instanceof Number || value instanceof Boolean) return value.toString();
        if (value instanceof Map<?, ?> m) {
            var parts = new StringJoiner(", ", "map(", ")");
            m.forEach((k, v) -> parts.add(quote((String) k) + ", " + literal(v)));
            return parts.toString();
        }
        if (value instanceof List<?> l) {
            var parts = new StringJoiner(", ", "Arrays.asList(", ")");
            l.forEach(v -> parts.add(literal(v)));
            return parts.toString();
        }
        return quote(value.toString());
    }
}
