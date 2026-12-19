package dev.openuifx;

import com.openui.lang.OpenUIArray;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import dev.openuifx.api.ActionRef;
import dev.openuifx.api.UINode;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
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
 * parameters. {@code 7} arrives as {@code 7.0}, so {@code "user" + args.get("id")} gives
 * {@code "user7.0"}. Read a count or an id with {@link #asLong(Object)} or
 * {@link #asInt(Object)}, which reject a fraction, and text with {@link #asString(Object)} or
 * {@link #text(Object)}, which print {@code 7} as {@code "7"} as JavaScript's
 * {@code String(7)} does. {@link #wholeNumber(Object)} is the lenient form that returns
 * {@code null} instead of throwing.
 *
 * <pre>{@code
 * view.setToolProvider(ToolProvider.of(Map.of("getUser", args -> CompletableFuture.supplyAsync(
 *         () -> users.find(OpenUIValues.asLong(args.get("id")))))));        // 7L, not 7.0
 * view.setToolProvider(ToolProvider.of(Map.of("ticket", args -> CompletableFuture.supplyAsync(
 *         () -> fetchJson("/tickets/" + OpenUIValues.asString(args.get("id")))))));   // "/tickets/7"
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
        throw new IllegalArgumentException("Expected a JSON object, got " + jsonType(value));
    }

    /** JavaScript's {@code typeof} for a value parsed from JSON, which holds no {@code undefined}. */
    private static String jsonType(OpenUIValue value) {
        if (value instanceof OpenUIValue.Str) return "string";
        if (value instanceof OpenUIValue.Num) return "number";
        if (value instanceof OpenUIValue.Bool) return "boolean";
        return "object";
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
     * Lists and maps of JSON data print as JSON. An action, such as a {@code Button}'s, prints as
     * the JSON {@link OpenUIView#getState()} gives it, as in {@code {"steps":[]}}, and a component
     * prints its name. Other objects print with {@code toString()}.
     *
     * @param value a value from state, tool arguments, action parameters or a component's props
     * @return the text
     */
    public static String text(Object value) {
        if (value == null) return "null";
        if (value instanceof String s) return s;
        if (value instanceof Number n) return numberText(n.doubleValue());
        if (value instanceof Boolean b) return b.toString();
        if (value instanceof OpenUIValue v) return text(toJava(v));
        if (value instanceof ActionRef action) return action.describe();
        if (value instanceof UINode node) return node.type();
        try {
            return of(json(value)).toJson();
        } catch (IllegalArgumentException notJson) {
            return value.toString();
        }
    }

    /** Lists and maps with any action or component in them replaced by its JSON or its name. */
    private static Object json(Object value) {
        if (value instanceof ActionRef action) {
            String text = action.describe();
            try {
                return toJava(fromJson(text));
            } catch (RuntimeException notJson) {
                return text;
            }
        }
        if (value instanceof UINode node) return node.type();
        if (value instanceof Map<?, ?> map) {
            var out = new LinkedHashMap<Object, Object>();
            map.forEach((key, item) -> out.put(key, json(item)));
            return out;
        }
        if (value instanceof java.util.Collection<?> list) {
            var out = new ArrayList<Object>(list.size());
            for (Object item : list) out.add(json(item));
            return out;
        }
        return value;
    }

    /** 2<sup>53</sup>: every whole number up to it in magnitude has an exact {@code double}. */
    private static final long EXACT = 1L << 53;

    /**
     * Reads a whole number, such as an id or a count, from a value that arrives as a
     * {@code Double}.
     *
     * @param value a value from state, tool arguments or action parameters
     * @return the number as a {@code Long}, or {@code null} if the value is not a number with no
     *         fractional part within &plusmn;2<sup>53</sup>, the range JavaScript counts exactly.
     *         A {@code Long}, {@code BigInteger} or {@code BigDecimal} outside that range is
     *         {@code null} too, rather than the nearest {@code double}.
     */
    public static Long wholeNumber(Object value) {
        if (!(value instanceof Number n)) return null;
        if (n instanceof Long || n instanceof Integer || n instanceof Short || n instanceof Byte
                || n instanceof java.util.concurrent.atomic.AtomicLong || n instanceof java.util.concurrent.atomic.AtomicInteger) {
            long whole = n.longValue();
            return whole >= -EXACT && whole <= EXACT ? whole : null;
        }
        if (n instanceof BigInteger || n instanceof BigDecimal) {
            var exact = n instanceof BigInteger b ? new BigDecimal(b) : (BigDecimal) n;
            if (exact.signum() != 0 && exact.stripTrailingZeros().scale() > 0) return null;
            if (exact.abs().compareTo(BigDecimal.valueOf(EXACT)) > 0) return null;
            return exact.longValue();
        }
        double d = n.doubleValue();
        if (d != Math.rint(d) || Math.abs(d) > EXACT) return null;
        return (long) d;
    }

    /**
     * Reads a whole number, such as an id or a count, as a {@code long}. Unlike
     * {@link #wholeNumber(Object)}, it throws for a value that is not one, so a fraction never
     * turns into a wrong id.
     *
     * <pre>{@code
     * long id = OpenUIValues.asLong(args.get("id"));   // 1.0 gives 1
     * }</pre>
     *
     * @param value a value from state, tool arguments or action parameters
     * @return the number, or {@code null} if the value is {@code null} or missing
     * @throws IllegalArgumentException if the value is not a number with no fractional part
     *         within &plusmn;2<sup>53</sup>, as {@link #wholeNumber(Object)} decides
     */
    public static Long asLong(Object value) {
        if (value == null) return null;
        Long whole = wholeNumber(value);
        if (whole == null) throw new IllegalArgumentException("Expected a whole number, got " + describe(value));
        return whole;
    }

    /**
     * Reads a whole number, such as an index or a count, as an {@code int}.
     *
     * @param value a value from state, tool arguments or action parameters
     * @return the number, or {@code null} if the value is {@code null} or missing
     * @throws IllegalArgumentException if the value is not a whole number, as
     *         {@link #asLong(Object)} decides, or does not fit in an {@code int}
     */
    public static Integer asInt(Object value) {
        Long whole = asLong(value);
        if (whole == null) return null;
        if (whole < Integer.MIN_VALUE || whole > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Expected a whole number that fits in an int, got " + text(value));
        return whole.intValue();
    }

    /**
     * Reads a value as text, the way a host builds a path or a key from it. Numbers print as
     * JavaScript prints them, so {@code 7.0} gives {@code "7"}; see {@link #text(Object)}.
     *
     * @param value a value from state, tool arguments or action parameters
     * @return the text, or {@code null} if the value is {@code null} or missing, where
     *         {@link #text(Object)} gives {@code "null"}
     */
    public static String asString(Object value) {
        return value == null ? null : text(value);
    }

    /** A value and its kind, for an error message: {@code 1.5}, {@code "7" (a string)}. */
    private static String describe(Object value) {
        if (value instanceof Number) return text(value);
        if (value instanceof String s) return of(s).toJson() + " (a string)";
        if (value instanceof Boolean b) return b + " (a boolean)";
        if (value instanceof Map<?, ?>) return "an object";
        if (value instanceof List<?>) return "an array";
        return value.getClass().getSimpleName();
    }

    /**
     * ECMA-262 Number::toString(10), as JavaScript's {@code String(number)} prints a number: the
     * fewest significant digits that read back as the same {@code double}, and of two such the
     * closer one. {@code 1 / 16777216} prints {@code 5.960464477539063e-8}. Java 17's
     * {@code Double.toString} is not always the shortest, and neither is lang-core 1.3.0's
     * {@code numToStr}, which takes the nearest value at each length and misses the other
     * neighbour.
     */
    static String numberText(double d) {
        if (Double.isNaN(d)) return "NaN";
        if (d == 0) return "0";
        if (Double.isInfinite(d)) return d > 0 ? "Infinity" : "-Infinity";
        if (d < 0) return "-" + numberText(-d);
        if (d < EXACT && d == Math.floor(d)) return Long.toString((long) d);
        var r = shortest(d).stripTrailingZeros();
        String digits = r.unscaledValue().toString();
        int k = digits.length();
        int n = k - r.scale();
        var out = new StringBuilder(k + 8);
        if (n >= k && n <= 21) {
            out.append(digits).append("0".repeat(n - k));
        } else if (n > 0 && n <= 21) {
            out.append(digits, 0, n).append('.').append(digits, n, k);
        } else if (n > -6 && n <= 0) {
            out.append("0.").append("0".repeat(-n)).append(digits);
        } else {
            int e = n - 1;
            out.append(digits.charAt(0));
            if (k > 1) out.append('.').append(digits, 1, k);
            out.append('e').append(e >= 0 ? '+' : '-').append(Math.abs(e));
        }
        return out.toString();
    }

    /** The positive decimal with the fewest digits that reads as {@code d}; of two, the closer, then the even. */
    private static BigDecimal shortest(double d) {
        var exact = new BigDecimal(d);
        for (int p = 1; p < 17; p++) {
            var down = exact.round(new MathContext(p, RoundingMode.FLOOR));
            var up = exact.round(new MathContext(p, RoundingMode.CEILING));
            boolean downReads = down.signum() > 0 && Double.parseDouble(down.toString()) == d;
            boolean upReads = Double.parseDouble(up.toString()) == d;
            if (downReads && upReads) {
                int closer = exact.subtract(down).compareTo(up.subtract(exact));
                if (closer != 0) return closer < 0 ? down : up;
                return down.unscaledValue().testBit(0) ? up : down;
            }
            if (downReads) return down;
            if (upReads) return up;
        }
        // Seventeen significant digits always read back.
        return exact.round(new MathContext(17, RoundingMode.HALF_EVEN));
    }
}
