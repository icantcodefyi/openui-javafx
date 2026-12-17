package dev.openuifx.adapter;

import com.openui.lang.*;

/**
 * Tells a tree that shows something apart from one that only nests empty containers.
 * A container left with no children, such as {@code Stack([missing])}, shows nothing.
 */
final class Content {
    private Content() {}

    static boolean shows(OpenUIElement root, Library library) {
        return root != null && element(root, library);
    }

    private static boolean element(OpenUIElement element, Library library) {
        var props = element.getProps();
        boolean any = false;
        for (String key : props.getKeys()) {
            var value = props.get(key);
            if (value == null || value.isNull()) continue;
            any = true;
            if (value(value, library)) return true;
        }
        // An element with no values shows itself only when it needs none, e.g. Separator().
        return !any && library.componentParams(element.getTypeName()).stream().noneMatch(ParamDef::getRequired);
    }

    private static boolean value(OpenUIValue value, Library library) {
        if (value == null || value.isNull()) return false;
        if (value instanceof OpenUIElement e) return element(e, library);
        if (value instanceof OpenUIArray array) {
            for (var item : array.getItems()) if (value(item, library)) return true;
            return false;
        }
        if (value instanceof OpenUIValue.Str s) return !s.getValue().isBlank();
        return true;
    }
}
