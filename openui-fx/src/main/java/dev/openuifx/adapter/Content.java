package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Tells a tree that shows something apart from one that only nests empty containers.
 * A container left with no children, such as {@code Stack([missing])}, shows nothing.
 *
 * <p>The evaluator shares one value for every use of a statement, so a tree of n
 * statements can hold 2^n occurrences. Each distinct value is judged once, by identity.
 */
final class Content {
    /** Distinct values one check may visit before it stops and assumes the tree shows something. */
    static final int VISIT_BUDGET = 200_000;

    private final Library library;
    private final Store store;
    // In progress values map to false, so a value that reaches itself contributes nothing.
    private final Map<OpenUIValue, Boolean> seen = new IdentityHashMap<>();
    private int visits;

    private Content(Library library, Store store) { this.library = library; this.store = store; }

    static boolean shows(OpenUIElement root, Library library, Store store) {
        return root != null && new Content(library, store).value(root);
    }

    private boolean value(OpenUIValue value) {
        if (value == null || value.isNull()) return false;
        if (value instanceof OpenUIValue.Str s) return !s.getValue().isBlank();
        if (!(value instanceof OpenUIElement) && !(value instanceof OpenUIArray)) return true;
        Boolean known = seen.get(value);
        if (known != null) return known;
        // A tree this large cannot be all empty containers in practice, and the
        // reconciler's render limit draws a visible notice for it anyway.
        if (++visits > VISIT_BUDGET) return true;
        seen.put(value, false);
        boolean shows = value instanceof OpenUIElement e ? element(e) : array((OpenUIArray) value);
        seen.put(value, shows);
        return shows;
    }

    private boolean array(OpenUIArray array) {
        for (var item : array.getItems()) if (value(item)) return true;
        return false;
    }

    private boolean element(OpenUIElement element) {
        var props = element.getProps();
        if ("Modal".equals(element.getTypeName())) {
            var open = props.get("open");
            if (open instanceof ReactiveAssign binding) open = store.get(binding.getTarget());
            if (!Boolean.TRUE.equals(Values.unwrap(open))) return false;
        }
        boolean any = false;
        for (String key : props.getKeys()) {
            var value = props.get(key);
            if (value == null || value.isNull()) continue;
            any = true;
            switch (key) {
                case "direction", "gap", "align", "justify", "wrap", "variant", "size",
                        "layout", "responsive", "height", "open", "visible", "disabled" -> { continue; }
            }
            if (value(value)) return true;
        }
        // An element with no values shows itself only when it needs none, e.g. Separator().
        return !any && library.componentParams(element.getTypeName()).stream().noneMatch(ParamDef::getRequired);
    }
}
