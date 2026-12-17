package dev.openuifx.monid;

import com.openui.lang.OpenUIArray;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON codec built on {@code com.openui:openui-lang}'s {@link OpenUIValue} parser,
 * avoiding extra runtime dependencies while preserving integer formatting on encode.
 */
final class MonidJson {
    private MonidJson() {}

    static Object parse(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Empty JSON payload");
        }
        return unwrap(OpenUIValue.Companion.fromJson(json));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> parseObject(String json) {
        Object parsed = parse(json);
        if (parsed instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new IllegalArgumentException("Expected JSON object");
    }

    static String encode(Object value) {
        StringBuilder out = new StringBuilder();
        writeValue(value, out);
        return out.toString();
    }

    private static Object unwrap(OpenUIValue value) {
        if (value == null || value.isNull()) return null;
        if (value instanceof OpenUIObject obj) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (String key : obj.getKeys()) {
                map.put(key, unwrap(obj.get(key)));
            }
            return Collections.unmodifiableMap(map);
        }
        if (value instanceof OpenUIArray arr) {
            List<Object> items = new ArrayList<>(arr.getSize());
            for (OpenUIValue item : arr.getItems()) {
                items.add(unwrap(item));
            }
            return Collections.unmodifiableList(items);
        }
        if (value instanceof OpenUIValue.Str s) return s.getValue();
        if (value instanceof OpenUIValue.Num n) return n.getValue();
        return value.boolOrNull();
    }

    private static void writeValue(Object value, StringBuilder out) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof String s) {
            writeString(s, out);
        } else if (value instanceof Boolean b) {
            out.append(b ? "true" : "false");
        } else if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            out.append(value);
        } else if (value instanceof Number n) {
            double d = n.doubleValue();
            if (!Double.isFinite(d)) {
                throw new IllegalArgumentException("Non-finite number in JSON payload: " + d);
            }
            long asLong = (long) d;
            if (d == (double) asLong && d >= -9007199254740991.0 && d <= 9007199254740991.0) {
                out.append(asLong);
            } else {
                out.append(d);
            }
        } else if (value instanceof Map<?, ?> map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) out.append(',');
                first = false;
                writeString(String.valueOf(entry.getKey()), out);
                out.append(':');
                writeValue(entry.getValue(), out);
            }
            out.append('}');
        } else if (value instanceof Iterable<?> list) {
            out.append('[');
            boolean first = true;
            for (Object item : list) {
                if (!first) out.append(',');
                first = false;
                writeValue(item, out);
            }
            out.append(']');
        } else {
            writeString(String.valueOf(value), out);
        }
    }

    private static void writeString(String s, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }
}
