package dev.openuifx;

import com.openui.lang.JsCoercion;
import com.openui.lang.OpenUIArray;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plain Java helpers for language values, so Java code never calls the Kotlin
 * {@code OpenUIValue.Companion}.
 *
 * <p>The language has one number type, as JavaScript does, so every number reaches Java as a
 * {@link Double}: in {@link OpenUIView#getState()}, state listeners, tool arguments and action
 * parameters. {@code 7} arrives as {@code 7.0}. Print a value with {@link #text(Object)}, which
 * gives {@code "7"} as JavaScript's {@code String(7)} does, or read a count or an id with
 * {@link #wholeNumber(Object)}.
 *
 * <pre>{@code
 * view.setToolProvider(ToolProvider.of(Map.of("ticket", args -> CompletableFuture.supplyAsync(
 *         () -> fetchJson("/tickets/" + OpenUIValues.text(args.get("id")))))));   // "/tickets/7"
 *
 * OpenUIObject badge = OpenUIValues.object("""
 *     {"type": "object", "properties": {"text": {"type": "string"}}, "required": ["text"]}
 *     """);
 * }</pre>
 */
public final class OpenUIValues {
    private OpenUIValues() {}

    /**
     * Parses JSON into a language value.
     *
     * @param json JSON text
     * @return the value
     * @throws IllegalArgumentException if the text is not valid JSON
     */
    public static OpenUIValue fromJson(String json) {
        return OpenUIValue.Companion.fromJson(json);
    }

    /**
     * Parses a JSON object, such as a component schema for
     * {@link LibrarySpec.Builder#add(String, OpenUIObject, String...)} or a function signature
     * for {@link LibrarySpec.Builder#function(String, OpenUIObject)}.
     *
     * @param json JSON text whose top level is an object
     * @return the object
     * @throws IllegalArgumentException if the text is not a JSON object
     */
    public static OpenUIObject object(String json) {
        OpenUIValue value = fromJson(json);
        if (value instanceof OpenUIObject object) return object;
        throw new IllegalArgumentException("Expected a JSON object, got " + JsCoercion.INSTANCE.typeOf(value));
    }

    /**
     * Converts Java data to a language value, for example the result of a custom function.
     *
     * @param value a {@code String}, {@code Number}, {@code Boolean}, {@code Map}, {@code List}
     *              or {@code null}, nested as JSON allows
     * @return the value
     */
    public static OpenUIValue of(Object value) {
        return OpenUIValue.Companion.from(value);
    }

    /**
     * Converts a language value, such as one from {@code view.getParseResult()}, to the plain
     * JSON data {@link OpenUIView#getState()} uses: {@code String}, {@code Double},
     * {@code Boolean}, an unmodifiable {@code List} or {@code Map}, or {@code null}. Components
     * and actions become their JSON form.
     *
     * @param value the value, or {@code null}
     * @return the data
     */
    public static Object toJava(OpenUIValue value) {
        if (value == null || value.isNull()) return null;
        if (value instanceof OpenUIObject object) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (String key : object.getKeys()) result.put(key, toJava(object.get(key)));
            return Collections.unmodifiableMap(result);
        }
        if (value instanceof OpenUIArray array) {
            List<Object> result = new ArrayList<>(array.getItems().size());
            for (OpenUIValue item : array.getItems()) result.add(toJava(item));
            return Collections.unmodifiableList(result);
        }
        if (value instanceof OpenUIValue.Str s) return s.getValue();
        if (value instanceof OpenUIValue.Num n) return n.getValue();
        Boolean bool = value.boolOrNull();
        if (bool != null) return bool;
        // Components, bindings and action plans: their JSON form, as getState() gives them.
        return toJava(fromJson(value.toJson()));
    }

    /**
     * Prints a value as JavaScript's {@code String(value)} does, so it reads as the model wrote
     * it in any default locale: {@code 7.0} prints {@code "7"}, {@code 0.125} prints
     * {@code "0.125"} and {@code 1e21} prints {@code "1e+21"}. Strings are returned as given,
     * booleans print {@code "true"} or {@code "false"}, and {@code null} prints {@code "null"}.
     * Lists and maps of JSON data print as JSON; other objects print with {@code toString()}.
     *
     * @param value a value from state, tool arguments or action parameters
     * @return the text
     */
    public static String text(Object value) {
        if (value == null) return "null";
        if (value instanceof String s) return s;
        if (value instanceof Number n) return JsCoercion.INSTANCE.numToStr(n.doubleValue());
        if (value instanceof Boolean b) return b.toString();
        if (value instanceof OpenUIValue v) return text(toJava(v));
        try {
            return of(value).toJson();
        } catch (IllegalArgumentException notJson) {
            return value.toString();
        }
    }

    /**
     * Reads a whole number, such as an id or a count, from a value that arrives as a
     * {@code Double}.
     *
     * @param value a value from state, tool arguments or action parameters
     * @return the number as a {@code Long}, or {@code null} if the value is not a number with no
     *         fractional part within &plusmn;2<sup>53</sup>, the range JavaScript counts exactly
     */
    public static Long wholeNumber(Object value) {
        if (!(value instanceof Number n)) return null;
        double d = n.doubleValue();
        if (d != Math.rint(d) || Math.abs(d) > 9007199254740992.0) return null;
        return (long) d;
    }
}
