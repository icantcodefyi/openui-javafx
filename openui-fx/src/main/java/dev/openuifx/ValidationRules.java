package dev.openuifx;

import com.openui.lang.*;
import java.util.*;

/**
 * Converts compact rules such as {@code ["required", "minLength:3"]} to the same form as
 * structured rules such as {@code {required: true, minLength: 3}}.
 *
 * <pre>{@code
 * List<ParsedRule> rules = ValidationRules.parse(List.of("required", "max:10"));
 * }</pre>
 */
public final class ValidationRules {
    private ValidationRules() {}

    /**
     * Parses a list of strings, ignoring other entries. Only the first colon separates a rule
     * from its argument. Numeric arguments of {@code min}, {@code max}, {@code minLength} and
     * {@code maxLength} become numbers.
     *
     * @param rules a {@code List}, an array or an {@code OpenUIArray}
     * @return the parsed rules, empty for any other input
     */
    public static List<ParsedRule> parse(Object rules) {
        if (rules instanceof OpenUIArray array)
            return parse(array.getItems().stream().map(OpenUIValue::stringOrNull).toList());
        if (rules instanceof Object[] array) return parse(Arrays.asList(array));
        if (!(rules instanceof List<?> list)) return List.of();
        return list.stream().filter(String.class::isInstance).map(String.class::cast)
                .map(ValidationRules::rule).toList();
    }

    private static ParsedRule rule(String input) {
        int colon = input.indexOf(':');
        if (colon < 0) return new ParsedRule(input, null);
        String name = input.substring(0, colon);
        String arg = input.substring(colon + 1);
        if (Set.of("min", "max", "minLength", "maxLength").contains(name)) {
            try {
                String token = arg.strip();
                double number;
                if (token.matches("0[xXbBoO].+")) {
                    int radix = switch (Character.toLowerCase(token.charAt(1))) {
                        case 'x' -> 16;
                        case 'b' -> 2;
                        default -> 8;
                    };
                    number = new java.math.BigInteger(token.substring(2), radix).doubleValue();
                } else if (token.matches("[+-]?(?:(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[Ee][+-]?[0-9]+)?|Infinity)")) {
                    number = Double.parseDouble(token);
                } else number = token.isEmpty() ? 0 : Double.NaN;
                if (!Double.isNaN(number)) return new ParsedRule(name, OpenUIValue.Companion.of(number));
            } catch (NumberFormatException ignored) {
                // Preserve nonnumeric arguments verbatim.
            }
        }
        return new ParsedRule(name, OpenUIValue.Companion.of(arg));
    }
}
