package dev.openuifx;

import com.openui.lang.*;
import java.util.*;
import static dev.openuifx.SpecValues.*;

final class Prompts {
    // Static prose from lang-core parser/prompt.ts at the pin in tools/upstream-tests/lang-core.py.
    private static final OpenUIObject SECTIONS = (OpenUIObject) OpenUIValue.Companion.fromJson(
            StandardLibrary.resource("prompt-sections.json"));

    private static String section(String key) { return str(SECTIONS, key); }

    private static boolean flag(OpenUIObject options, String name, boolean fallback) {
        return options.get(name) == null ? fallback : Boolean.TRUE.equals(options.get(name).boolOrNull());
    }

    private static String line(OpenUIObject definition) {
        String description = str(definition, "description");
        return str(definition, "signature") + (description == null || description.isEmpty() ? "" : " — " + description);
    }

    private static String extra(String section, List<String> calls) {
        return section.replace("\n@@EXTRA@@", calls.isEmpty() ? "" : "\n" + String.join("\n", calls));
    }

    static String local(OpenUIObject spec, OpenUIObject options) {
        String root = Objects.toString(str(spec, "root"), "Root");
        var tools = strings(options, "tools");
        boolean toolCalls = flag(options, "toolCalls", !tools.isEmpty());
        boolean bindings = flag(options, "bindings", toolCalls);
        int mode = (toolCalls ? 2 : 0) + (bindings ? 1 : 0);
        var components = obj(spec, "components");
        var functions = obj(spec, "functions");
        var actions = obj(spec, "actions");
        var signatures = components.getKeys().stream().map(k -> str(obj(components, k), "signature")).toList();
        boolean restricted = signatures.stream().anyMatch(s -> s.matches(".*[:|] @[A-Z].*"));
        boolean hasActions = restricted || signatures.stream().anyMatch(s -> s.contains("ActionExpression"));
        var parts = new ArrayList<String>();
        parts.add(Objects.toString(str(options, "preamble"), section("preamble")));
        parts.add(section("syntax" + mode).replace("@@ROOT@@", root));
        var lines = new ArrayList<>(List.of("## Component Signatures", "",
                "Arguments marked with ? are optional. Sub-components can be inline or referenced; prefer references for better streaming."));
        if (hasActions) {
            String steps = section("steps" + mode);
            for (String name : actions.getKeys()) steps += ", @" + name;
            lines.add("Props typed `ActionExpression` accept one @step, or Action([@steps...]) for several. See the Action section for available steps (" + steps + ").");
            if (restricted) lines.add("Props typed like `@OpenUrl | @ToAssistant` accept only the steps listed.");
        }
        if (bindings || signatures.stream().anyMatch(s -> s.contains("$binding")))
            lines.add("Props marked `$binding<type>` accept a `$variable` reference for two-way binding.");
        var remaining = new LinkedHashSet<>(components.getKeys());
        for (var item : items(spec, "componentGroups")) {
            var group = (OpenUIObject) item;
            lines.add("\n### " + str(group, "name"));
            for (String name : strings(group, "components"))
                if (remaining.remove(name)) lines.add(line(obj(components, name)));
            lines.addAll(strings(group, "notes"));
        }
        if (!remaining.isEmpty()) lines.add(items(spec, "componentGroups").isEmpty() ? "" : "\n### Other");
        for (String name : remaining) lines.add(line(obj(components, name)));
        parts.add(String.join("\n", lines));
        var custom = functions.getKeys().stream().map(k -> "@" + line(obj(functions, k))).toList();
        if (flag(options, "builtinFunctions", mode != 0))
            parts.add(extra(section(toolCalls ? "functions1" : "functions0"), custom));
        else if (!custom.isEmpty()) parts.add("## Built-in Functions\n\n" + String.join("\n", custom));
        if (toolCalls) {
            parts.add(section("query"));
            parts.add(section("mutation"));
        }
        var steps = actions.getKeys().stream().map(k -> "- @" + line(obj(actions, k))).toList();
        if (hasActions) parts.add(extra(section("actions" + mode), steps));
        else if (!steps.isEmpty()) parts.add("## Action — Button Behavior\n\nPass one step, or Action([...]) with several steps, as a button's action.\n\nAvailable steps:\n" + String.join("\n", steps));
        if (mode == 3) parts.add(section("filters"));
        if (toolCalls) parts.add(section("workflow"));
        if (!tools.isEmpty()) parts.add(section("tools").replace("@@TOOLS@@", String.join("\n- ", tools)));
        parts.add(section("stream" + mode).replace("@@ROOT@@", root));
        var examples = new ArrayList<>(strings(options, "examples"));
        examples.addAll(strings(options, "toolExamples"));
        if (!examples.isEmpty()) parts.add("## Examples\n\n" + String.join("\n\n", examples) + "\n");
        if (flag(options, "editMode", false)) parts.add(section("edit"));
        if (flag(options, "inlineMode", false)) parts.add(section("inline"));
        String result = String.join("\n\n", parts) + "\n" + section("rules" + mode).replace("@@ROOT@@", root);
        var rules = strings(options, "additionalRules");
        return rules.isEmpty() ? result : result + "\n\n- " + String.join("\n- ", rules);
    }

    /**
     * lang-core's pickCloudPromptOptions: the keys Cloud reads, in a fixed order, each only if
     * JavaScript counts its value as true, so an empty preamble is left out.
     */
    private static Map<String, Object> pickCloud(OpenUIObject options) {
        var picked = new LinkedHashMap<String, Object>();
        for (String key : List.of("examples", "preamble", "additionalRules"))
            if (truthy(options.get(key))) picked.put(key, options.get(key));
        return picked;
    }

    private static boolean truthy(OpenUIValue value) {
        if (value == null || value.isNull()) return false;
        if (value instanceof OpenUIValue.Str s) return !s.getValue().isEmpty();
        if (value instanceof OpenUIValue.Num n) return n.getValue() != 0 && !Double.isNaN(n.getValue());
        Boolean bool = value.boolOrNull();
        return bool == null || bool;
    }

    static String cloud(OpenUIObject spec, OpenUIObject options, String instructions) {
        var config = new LinkedHashMap<String, Object>();
        var picked = pickCloud(options);
        if (spec == null) {
            if (!picked.isEmpty()) throw new IllegalArgumentException("promptOptions requires a library");
            config.put("libraryVersion", "0.1.0");
        } else {
            var defs = obj(obj(spec, "schema"), "$defs");
            var errors = new ArrayList<String>();
            String root = str(spec, "root");
            if (defs.getSize() == 0) errors.add("Missing schema.$defs");
            if (root != null && defs.get(root) == null) errors.add("Root component \"" + root + "\" was not found");
            if (spec.get("root") != null && (root == null || root.isEmpty())) errors.add("Expected a non-empty root name");
            for (String name : defs.getKeys()) {
                if (!(defs.get(name) instanceof OpenUIObject def)) {
                    errors.add(name + " must be an object component schema");
                    continue;
                }
                if (def.get("properties") != null && !(def.get("properties") instanceof OpenUIObject))
                    errors.add(name + "/properties must be an object");
                if (def.get("required") != null && (!(def.get("required") instanceof OpenUIArray)
                        || strings(def, "required").contains(null))) {
                    errors.add(name + "/required must be an array of property names");
                } else {
                    for (String key : strings(def, "required"))
                        if (obj(def, "properties").get(key) == null) errors.add("Missing required property \"" + key + "\"");
                }
                validateRefs(def.get("properties"), defs, errors);
            }
            for (var item : items(spec, "componentGroups")) {
                if (!(item instanceof OpenUIObject group) || str(group, "name") == null
                        || !(group.get("components") instanceof OpenUIArray)) {
                    errors.add("Expected a component group with a name and components array");
                    continue;
                }
                for (String name : strings(group, "components"))
                    if (name == null || defs.get(name) == null) errors.add("Unknown component " + name);
            }
            if (!errors.isEmpty()) throw new IllegalArgumentException("Invalid library: " + String.join(". ", errors));
            // lang-core 1.3.1 (#1974): `openui generate --spec` writes the library's prompt options
            // into the spec. Cloud rejects them inside chatLibrary, so they go to systemPromptOptions.
            var fromSpec = pickCloud(obj(spec, "promptOptions"));
            if (!fromSpec.isEmpty() && !picked.isEmpty()
                    && !object(fromSpec).toJson().equals(object(picked).toJson()))
                throw new IllegalArgumentException("Different promptOptions cannot be set both inside the spec "
                        + "(its \"promptOptions\") and in the options argument. Drop one.");
            config.put("chatLibrary", with(with(spec, "components", null), "promptOptions", null));
            if (picked.isEmpty()) picked = fromSpec;
            if (!picked.isEmpty()) config.put("systemPromptOptions", picked);
        }
        return "]]>openui:config\n" + object(config).toJson()
                + (instructions == null || instructions.isEmpty() ? "" : "\n" + instructions);
    }

    private static void validateRefs(OpenUIValue node, OpenUIObject defs, List<String> errors) {
        if (node instanceof OpenUIObject o) {
            if (o.get("$ref") != null && (ref(o) == null || defs.get(ref(o)) == null))
                errors.add("Unresolvable $ref \"" + str(o, "$ref") + "\"");
            for (String key : o.getKeys()) validateRefs(o.get(key), defs, errors);
        } else if (node instanceof OpenUIArray a) {
            for (var item : a.getItems()) validateRefs(item, defs, errors);
        }
    }
}
