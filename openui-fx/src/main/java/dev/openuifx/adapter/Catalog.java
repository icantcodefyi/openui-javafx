package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.*;

/** Kotlin 1.3 compatibility: adapts the pinned module's schema through {@link LangInternals}. */
final class Catalog {
    private Catalog() {}

    static Library forRenderer(Library source) {
        var schema = LangInternals.schema(source);
        if (schema == null || !(schema.get("$defs") instanceof OpenUIObject defs)) return source;
        var adapted = defs;
        for (String name : source.getComponentNames()) {
            if (!(defs.get(name) instanceof OpenUIObject component)
                    || !(component.get("properties") instanceof OpenUIObject props)) continue;
            var updated = props;
            for (String key : props.getKeys()) {
                if (!(props.get(key) instanceof OpenUIObject prop) || !(prop.get("anyOf") instanceof OpenUIArray options)
                        || !options.getItems().stream().allMatch(v -> v instanceof OpenUIObject o
                        && o.get("type") != null && o.get("$ref") == null)) continue;
                if (primitive(options)) {
                    // §8.2: a value that matches no option is a type-mismatch. openui-lang checks each
                    // option, then turns a number or boolean into text when an option is a plain string,
                    // so a Chips default of 3 would pass as "3". An option with an enum key is not plain
                    // to it, and a null enum leaves the option's own type check unchanged.
                    var checked = options.getItems().stream().map(v -> plainString((OpenUIObject) v)
                            ? with((OpenUIObject) v, "enum", Values.NIL) : v).toList();
                    if (!checked.equals(options.getItems())) updated = with(updated, key, with(prop, "anyOf", checked));
                } else {
                    // lang-core skips composite data checks, and openui-lang would drop a whole object
                    // for one bad key. Keep component and action references intact.
                    updated = with(updated, key, with(prop, "anyOf", List.of(Map.of())));
                }
            }
            if (updated != props) adapted = with(adapted, name, with(component, "properties", updated));
        }
        if (defs.get("ActionExpression") instanceof OpenUIObject action
                && action.get("anyOf") instanceof OpenUIArray options) {
            var alternatives = new ArrayList<>(options.getItems());
            // §6.3 keeps arrays as data. Only admit custom-step literals to Kotlin's
            // own-step filter. A fabricated builtin must not become dispatchable.
            var custom = Map.of("type", "object", "required", List.of("type"),
                    "properties", Map.of("type", Map.of("const", "custom_action")));
            var plan = Map.of("type", "object", "required", List.of("steps"),
                    "properties", Map.of("steps", Map.of("type", "array", "items", custom)));
            for (var extra : List.of(Values.of(Map.of("type", "array")), Values.of(plan)))
                if (!alternatives.contains(extra)) alternatives.add(extra);
            if (alternatives.size() != options.getSize())
                adapted = with(adapted, "ActionExpression", with(action, "anyOf", alternatives));
        }
        if (adapted == defs) return source;
        var components = new LinkedHashMap<String, Object>();
        for (String name : source.getComponentNames()) {
            var bindings = source.componentParams(name).stream().map(ParamDef::getName)
                    .filter(key -> source.isBindable(name, key)).toList();
            components.put(name, Map.of("bindable", bindings));
        }
        var updated = with(schema, "$defs", adapted);
        var spec = Map.of("root", Values.of(source.getRootName()), "schema", updated, "components", components);
        return Library.Companion.fromSpec((OpenUIObject) Values.of(spec), LangInternals.functions(source));
    }

    private static final Set<String> SCALARS = Set.of("string", "number", "integer", "boolean", "null");

    /** Whether each option is a scalar, an enum or constant, or an array of those. */
    private static boolean primitive(OpenUIArray options) {
        return options.getItems().stream().allMatch(option -> scalar(option) || option instanceof OpenUIObject o
                && Values.of("array").equals(o.get("type")) && (o.get("items") == null || scalar(o.get("items"))));
    }

    private static boolean scalar(OpenUIValue schema) {
        return schema instanceof OpenUIObject o && o.get("$ref") == null && o.get("anyOf") == null
                && (o.get("enum") instanceof OpenUIArray || o.get("const") != null
                || o.get("type") instanceof OpenUIValue.Str type && SCALARS.contains(type.getValue()));
    }

    private static boolean plainString(OpenUIObject option) {
        return Values.of("string").equals(option.get("type")) && option.get("enum") == null && option.get("const") == null;
    }

    private static OpenUIObject with(OpenUIObject original, String key, Object value) {
        Map<String, Object> entries = new LinkedHashMap<>();
        for (String name : original.getKeys()) entries.put(name, original.get(name));
        entries.put(key, value);
        return (OpenUIObject) Values.of(entries);
    }
}
