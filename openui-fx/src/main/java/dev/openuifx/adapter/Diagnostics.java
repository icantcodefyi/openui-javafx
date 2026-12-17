package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Words type-mismatch diagnostics the way lang-core does. openui-lang 1.3.0 checks a slot that
 * refers to a definition, such as an action, against each alternative and lists their JSON types:
 * {@code expects object | object | object | array | object}. lang-core names a referenced slot by
 * its definition ({@code expects CardBox}), so this names it {@code ActionExpression}. A list
 * that is not a reference keeps each type once. Not part of OpenUI/FX's API.
 */
public final class Diagnostics {
    private Diagnostics() {}

    private static final String TYPE = "(?:object|array|string|number|boolean|null|integer)";
    private static final Pattern UNION = Pattern.compile(
            "^(field \"([^\"]*)\" expects )(" + TYPE + "(?: \\| " + TYPE + ")+)( but got .*)$", Pattern.DOTALL);

    /**
     * Returns the errors with readable type-mismatch messages.
     *
     * @param library the library the program was checked against
     * @param errors  the errors as reported
     * @return the same list if nothing changed, otherwise a new list
     */
    public static List<OpenUIError> readable(Library library, List<OpenUIError> errors) {
        List<OpenUIError> out = null;
        for (int i = 0; i < errors.size(); i++) {
            var error = errors.get(i);
            var next = readable(library, error);
            if (next != error && out == null) out = new ArrayList<>(errors.subList(0, i));
            if (out != null) out.add(next);
        }
        return out == null ? errors : List.copyOf(out);
    }

    static OpenUIError readable(Library library, OpenUIError error) {
        if (error.getCode() != OpenUIErrorCode.TypeMismatch || error.getMessage() == null) return error;
        var match = UNION.matcher(error.getMessage());
        if (!match.matches()) return error;
        String expected = definition(library, error.getComponent(), match.group(2));
        if (expected == null) expected = String.join(" | ", new LinkedHashSet<>(List.of(match.group(3).split(" \\| "))));
        String message = match.group(1) + expected + match.group(4);
        return new OpenUIError(error.getSource(), error.getCode(), message, error.getStatementId(), error.getComponent(),
                error.getPath(), error.getToolName(), error.getHint(), error.getSeverity());
    }

    /** The definition a component's prop at a JSON pointer refers to, or null. */
    static String definition(Library library, String component, String pointer) {
        if (component == null || pointer == null || !pointer.startsWith("/")) return null;
        var schema = LangInternals.schema(library);
        if (schema == null || !(schema.get("$defs") instanceof OpenUIObject defs)) return null;
        OpenUIValue node = defs.get(component);
        for (String part : pointer.substring(1).split("/")) {
            node = resolve(defs, node);
            if (!(node instanceof OpenUIObject object)) return null;
            if (part.chars().allMatch(Character::isDigit) && !part.isEmpty() && object.get("items") != null) {
                node = object.get("items");
            } else if (object.get("properties") instanceof OpenUIObject props) {
                node = props.get(part);
            } else {
                return null;
            }
        }
        if (node instanceof OpenUIObject object && object.get("$ref") instanceof OpenUIValue.Str ref
                && ref.getValue().startsWith("#/$defs/")) return ref.getValue().substring("#/$defs/".length());
        return null;
    }

    private static OpenUIValue resolve(OpenUIObject defs, OpenUIValue node) {
        for (int depth = 0; depth < 8 && node instanceof OpenUIObject object
                && object.get("$ref") instanceof OpenUIValue.Str ref && ref.getValue().startsWith("#/$defs/"); depth++) {
            node = defs.get(ref.getValue().substring("#/$defs/".length()));
        }
        return node;
    }
}
