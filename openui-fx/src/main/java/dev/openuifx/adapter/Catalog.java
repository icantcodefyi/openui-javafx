package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.*;

/** Kotlin 1.3 compatibility. Keep access to the pinned module's internal schema here. */
final class Catalog {
    private Catalog() {}

    static Library forRenderer(Library source) {
        // §6.3: an array in an action position remains data. Kotlin checks unions
        // more strictly than lang-core, which would otherwise drop the whole prop.
        var schema = source.getSchema$com_openui_openui_lang();
        if (schema == null || !(schema.get("$defs") instanceof OpenUIObject defs)
                || !(defs.get("ActionExpression") instanceof OpenUIObject action)
                || !(action.get("anyOf") instanceof OpenUIArray options)) return source;
        for (var option : options.getItems()) {
            if (option instanceof OpenUIObject o && Values.of("array").equals(o.get("type"))) return source;
        }
        var alternatives = new ArrayList<>(options.getItems());
        alternatives.add(Values.of(Map.of("type", "array")));
        var components = new LinkedHashMap<String, Object>();
        for (String name : source.getComponentNames()) {
            var bindings = source.componentParams(name).stream().map(ParamDef::getName)
                    .filter(key -> source.isBindable(name, key)).toList();
            components.put(name, Map.of("bindable", bindings));
        }
        var updated = with(schema, "$defs", with(defs, "ActionExpression", with(action, "anyOf", alternatives)));
        var spec = Map.of("root", Values.of(source.getRootName()), "schema", updated, "components", components);
        return Library.Companion.fromSpec((OpenUIObject) Values.of(spec), source.getFunctions$com_openui_openui_lang());
    }

    private static OpenUIObject with(OpenUIObject original, String key, Object value) {
        Map<String, Object> entries = new LinkedHashMap<>();
        for (String name : original.getKeys()) entries.put(name, original.get(name));
        entries.put(key, value);
        return (OpenUIObject) Values.of(entries);
    }
}
