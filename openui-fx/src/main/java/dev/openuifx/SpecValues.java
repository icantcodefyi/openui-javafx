package dev.openuifx;

import com.openui.lang.*;
import java.util.*;

final class SpecValues {
    private SpecValues() {}

    static OpenUIObject object(Object input) {
        return (OpenUIObject) OpenUIValue.Companion.from(input);
    }

    static OpenUIObject obj(OpenUIObject parent, String key) {
        return parent.get(key) instanceof OpenUIObject child ? child : OpenUIObject.Companion.getEmpty();
    }

    static String str(OpenUIObject parent, String key) {
        return parent.get(key) == null ? null : parent.get(key).stringOrNull();
    }

    static List<OpenUIValue> items(OpenUIObject parent, String key) {
        return parent.get(key) instanceof OpenUIArray a ? a.getItems() : List.of();
    }

    static List<String> strings(OpenUIObject parent, String key) {
        return items(parent, key).stream().map(OpenUIValue::stringOrNull).toList();
    }

    static Map<String, Object> copy(OpenUIObject source) {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : source.getKeys()) fields.put(key, source.get(key));
        return fields;
    }

    static OpenUIObject with(OpenUIObject source, String key, Object value) {
        var fields = copy(source);
        if (value == null) fields.remove(key);
        else fields.put(key, value);
        return object(fields);
    }

    static String ref(OpenUIObject schema) {
        String ref = str(schema, "$ref");
        return ref != null && ref.startsWith("#/$defs/") ? ref.substring(8) : null;
    }
}
