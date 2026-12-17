package dev.openuifx;

import com.openui.lang.*;
import java.util.*;
import java.util.stream.Collectors;
import static dev.openuifx.SpecValues.*;

/** Immutable OpenUI library definition shared by the prompt generator and parser.
 * Register the corresponding JavaFX renderers separately in ComponentRegistry. */
public final class LibrarySpec {
    private final OpenUIObject spec;

    /** Imports a generated spec, retaining signatures, groups and parser metadata. */
    public LibrarySpec(OpenUIObject spec) {
        this.spec = Objects.requireNonNull(spec);
    }

    /** Reads a JSON spec such as StandardLibrary.spec(). */
    public static LibrarySpec fromJson(String json) {
        return new LibrarySpec((OpenUIObject) OpenUIValue.Companion.fromJson(json));
    }

    /** Starts a library with a named root. Add its definition before building. */
    public static Builder builder(String root) {
        return new Builder(object(Map.of("root", root)));
    }

    /** Starts an independent revision. A derived library has no id unless explicitly assigned. */
    public Builder extend() { return new Builder(with(spec, "id", null)); }

    /** Returns the complete wire spec. */
    public OpenUIObject toSpec() { return spec; }

    /** Returns the JSON schema with named definitions and references. */
    public OpenUIObject schema() { return obj(spec, "schema"); }

    /** Compiles the spec for a view. For custom function implementations use Library.Companion.fromSpec. */
    public Library library() { return Library.Companion.fromSpec(spec, Map.of()); }

    /** Generates a self-hosted system prompt. */
    public String prompt() { return prompt(Map.of()); }

    /** Accepts lang-core flags, preamble, examples, additionalRules and lists of tool names. */
    public String prompt(Map<String, ?> options) { return Prompts.local(spec, object(options)); }

    /** Encodes the Cloud request config and optional instructions. A null library selects built-in chat. */
    public static String cloudPrompt(LibrarySpec library, Map<String, ?> options, String instructions) {
        return Prompts.cloud(library == null ? null : library.spec, object(options), instructions);
    }

    /** Builds from ordered JSON Schema property definitions. Slots are component unions. */
    public static final class Builder {
        private static final OpenUIObject ACTION_DEFS = (OpenUIObject) OpenUIValue.Companion.fromJson(
                StandardLibrary.resource("action-definitions.json"));
        private final OpenUIObject base;
        private final Map<String, OpenUIObject> components = new LinkedHashMap<>();
        private final Map<String, List<String>> slots = new LinkedHashMap<>();
        private final Set<String> removed = new LinkedHashSet<>(), overridden = new HashSet<>();
        private final List<Object> groups;
        private final Map<String, OpenUIObject> functions = new LinkedHashMap<>(), actions = new LinkedHashMap<>();
        private String id;

        private Builder(OpenUIObject base) {
            this.base = base;
            var schema = obj(base, "schema");
            var defs = obj(schema, "$defs");
            var names = obj(schema, "properties").getKeys();
            if (names.isEmpty()) names = obj(base, "components").getKeys();
            if (names.isEmpty()) names = defs.getKeys();
            for (String name : names) components.put(name, obj(defs, name));
            groups = new ArrayList<>(items(base, "componentGroups"));
        }

        /** Sets a public version identifier. */
        public Builder id(String id) { this.id = id; return this; }

        /** Adds a JSON Schema object, optionally inserting it into Parent or Parent.prop slots. */
        public Builder add(String name, OpenUIObject definition, String... targets) {
            if (components.putIfAbsent(name, definition) != null)
                throw new IllegalArgumentException("Component \"" + name + "\" already exists. Use override.");
            slots.put(name, List.of(targets));
            return this;
        }

        /** Replaces a definition. All references resolve by name. */
        public Builder override(String name, OpenUIObject definition) {
            if (!components.containsKey(name)) throw new IllegalArgumentException("Cannot override \"" + name + "\"");
            if (!overridden.add(name)) throw new IllegalArgumentException(name + " is overridden twice");
            components.put(name, definition);
            return this;
        }

        /** Removes components from unions and groups at build time. */
        public Builder remove(String... names) { removed.addAll(List.of(names)); return this; }

        /** Adds a prompt group with name, components and optional notes. */
        public Builder group(OpenUIObject group) { groups.add(group); return this; }

        /** Declares a function with params, description and optional returns schemas. */
        public Builder function(String name, OpenUIObject call) {
            if (functions.putIfAbsent(name, call) != null) collision("Function", name);
            return this;
        }

        /** Declares an action with params and description. */
        public Builder action(String name, OpenUIObject call) {
            if (actions.putIfAbsent(name, call) != null) collision("Action", name);
            return this;
        }

        private static void collision(String kind, String name) {
            throw new IllegalArgumentException(kind + " \"" + name + "\" collides with another call or component");
        }

        /** Validates names and applies all slot changes together, including recursive references. */
        public LibrarySpec build() {
            String root = str(base, "root");
            var schema = obj(base, "schema");
            var defs = copy(obj(schema, "$defs"));
            var names = new LinkedHashSet<>(components.keySet());
            for (String name : removed) {
                if (slots.containsKey(name) || overridden.contains(name))
                    throw new IllegalArgumentException(name + " is added or overridden in the same call");
                if (!names.remove(name)) throw new IllegalArgumentException(name + " is not in the library");
                if (name.equals(root)) throw new IllegalArgumentException("Cannot remove the library root");
                defs.remove(name);
            }
            if (root != null && !names.contains(root)) throw new IllegalArgumentException("Missing root " + root);
            var result = with(base, "id", id);
            var claimed = new HashSet<>(names);
            claimed.addAll(OpenUISerializer.BUILTINS);
            claimed.addAll(List.of("Action", "Query", "Mutation"));
            for (String kind : List.of("functions", "actions")) {
                var calls = copy(obj(schema, kind));
                var signatures = copy(obj(base, kind));
                var added = kind.equals("functions") ? functions : actions;
                for (String name : calls.keySet()) if (!claimed.add(name)) collision(kind, name);
                for (var entry : added.entrySet()) {
                    String name = entry.getKey();
                    if (!claimed.add(name)) collision(kind.equals("functions") ? "Function" : "Action", name);
                    var call = entry.getValue();
                    var params = obj(call, "params");
                    calls.put(name, call);
                    String signature = signature(name, params);
                    if (call.get("returns") != null) signature += " → " + type(obj(call, "returns"));
                    signatures.put(name, describe(signature, call));
                    if (kind.equals("actions")) defs.put(name, object(Map.of("type", "object", "properties",
                            Map.of("type", Map.of("const", name), "params", params), "required", List.of("type", "params"))));
                }
                if (!calls.isEmpty()) {
                    schema = with(schema, kind, calls);
                    result = with(result, kind, signatures);
                }
            }
            var placements = placements(names);
            var props = new LinkedHashMap<String, Object>();
            var signatures = new LinkedHashMap<String, Object>();
            for (String name : names) {
                var original = components.get(name);
                var def = rewrite(name, original, placements);
                defs.put(name, def);
                props.put(name, Map.of("$ref", "#/$defs/" + name));
                var previous = obj(obj(base, "components"), name);
                if (!original.equals(def) || overridden.contains(name) || str(previous, "signature") == null)
                    previous = describe(signature(name, def), def);
                signatures.put(name, previous);
            }
            for (String name : names) includeActionDefs((OpenUIValue) defs.get(name), defs);
            schema = with(with(schema, "$defs", defs), "properties", props);
            if (base.get("schema") == null) {
                schema = with(with(with(schema, "type", "object"), "additionalProperties", false),
                        "$schema", "https://json-schema.org/draft/2020-12/schema");
            }
            if (schema.get("required") != null || base.get("schema") == null)
                schema = with(schema, "required", List.copyOf(names));
            if (!groups.isEmpty()) result = with(result, "componentGroups", groups.stream().map(SpecValues::object)
                    .map(g -> with(g, "components", strings(g, "components").stream().filter(names::contains).toList()))
                    .filter(g -> !items(g, "components").isEmpty()).toList());
            return new LibrarySpec(with(with(result, "schema", schema), "components", signatures));
        }

        private void includeActionDefs(OpenUIValue value, Map<String, Object> defs) {
            if (value instanceof OpenUIObject o) {
                String name = ref(o);
                if (name != null && ACTION_DEFS.get(name) != null) defs.putIfAbsent(name, ACTION_DEFS.get(name));
                for (String key : o.getKeys()) includeActionDefs(o.get(key), defs);
            } else if (value instanceof OpenUIArray a) {
                for (var item : a.getItems()) includeActionDefs(item, defs);
            }
        }

        private Map<String, Set<String>> placements(Set<String> names) {
            var paths = new LinkedHashSet<String>();
            for (String name : names) {
                var props = obj(components.get(name), "properties");
                for (String key : props.getKeys()) {
                    var field = obj(props, key);
                    while (field.get("items") instanceof OpenUIObject inner) field = inner;
                    if (items(field, "anyOf").stream().anyMatch(v -> v instanceof OpenUIObject o && components.containsKey(ref(o))))
                        paths.add(name + "." + key);
                }
            }
            var result = new HashMap<String, Set<String>>();
            slots.forEach((child, targets) -> {
                for (String target : targets) {
                    String parent = target.split("\\.")[0];
                    var candidates = paths.stream().filter(p -> p.startsWith(parent + ".")).toList();
                    if (candidates.isEmpty()) throw new IllegalArgumentException("\"" + parent
                            + "\" has no content slot. A union is required; a single component type (z.array(A.ref), A.ref.optional()) is not one.");
                    String path = parent.equals(target) && candidates.size() == 1 ? candidates.get(0) : target;
                    if (!paths.contains(path)) throw new IllegalArgumentException("Candidates: " + String.join(", ", candidates) + ".");
                    result.computeIfAbsent(path, k -> new LinkedHashSet<>()).add(child);
                }
            });
            return result;
        }

        private OpenUIObject rewrite(String path, OpenUIObject node, Map<String, Set<String>> placements) {
            if (removed.contains(ref(node))) throw new IllegalArgumentException(path + " loses its only type allowed");
            if (node.get("properties") instanceof OpenUIObject props) {
                var updated = copy(props);
                for (String key : props.getKeys()) if (props.get(key) instanceof OpenUIObject child)
                    updated.put(key, rewrite(path + "." + key, child, placements));
                node = with(node, "properties", updated);
            }
            if (node.get("items") instanceof OpenUIObject inner)
                node = with(node, "items", rewrite(path, inner, placements));
            if (node.get("anyOf") instanceof OpenUIArray union) {
                var options = new ArrayList<OpenUIValue>();
                for (var member : union.getItems()) {
                    if (member instanceof OpenUIObject o && removed.contains(ref(o))) continue;
                    options.add(member);
                }
                for (String name : placements.getOrDefault(path, Set.of())) {
                    var pointer = object(Map.of("$ref", "#/$defs/" + name));
                    if (!options.contains(pointer)) options.add(pointer);
                }
                if (options.isEmpty()) throw new IllegalArgumentException(path + " loses its only type allowed");
                node = with(node, "anyOf", options);
            }
            return node;
        }

        private OpenUIObject describe(String signature, OpenUIObject def) {
            return with(object(Map.of("signature", signature)), "description", str(def, "description"));
        }

        private String signature(String name, OpenUIObject def) {
            var props = obj(def, "properties");
            var required = strings(def, "required");
            var args = new StringJoiner(", ", name + "(", ")");
            for (String key : props.getKeys())
                args.add(key + (required.contains(key) ? ": " : "?: ") + type(obj(props, key)));
            return args.toString();
        }

        private String type(OpenUIObject def) {
            String name = ref(def);
            if (name != null) return actions.containsKey(name) || obj(base, "actions").get(name) != null
                    || Set.of("Run", "OpenUrl", "ToAssistant", "Set", "Reset").contains(name) ? "@" + name : name;
            if (def.get("items") instanceof OpenUIObject inner)
                return (inner.get("anyOf") == null ? type(inner) : "(" + type(inner) + ")") + "[]";
            if (def.get("anyOf") != null) return items(def, "anyOf").stream().map(SpecValues::object)
                    .map(this::type).collect(Collectors.joining(" | "));
            if (def.get("enum") != null) return items(def, "enum").stream().map(OpenUIValue::toJson)
                    .collect(Collectors.joining(" | "));
            if (def.get("const") != null) return def.get("const").toJson();
            return Objects.toString(str(def, "type"), "any");
        }
    }
}
