package dev.openuifx;

import com.openui.lang.*;
import java.util.*;
import java.util.stream.Collectors;
import static dev.openuifx.SpecValues.*;

/**
 * An immutable library definition, shared by the system prompt and the parser. Extend the
 * standard spec to add a component, then build the view from the same spec. Register the
 * component's renderer separately in a {@code ComponentRegistry}.
 *
 * <pre>{@code
 * LibrarySpec spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend()
 *         .add("Rating", ratingSchema, "Card.children")
 *         .build();
 * String systemPrompt = spec.prompt();
 * OpenUIView view = new OpenUIView(spec.library(), registry);
 * }</pre>
 */
public final class LibrarySpec {
    private final OpenUIObject spec;

    /**
     * Imports a generated spec, keeping signatures, groups and parser metadata.
     *
     * @param spec the wire spec object
     */
    public LibrarySpec(OpenUIObject spec) {
        this.spec = Objects.requireNonNull(spec);
    }

    /**
     * Reads a JSON spec such as {@code StandardLibrary.spec()}.
     *
     * @param json the spec JSON
     * @return the spec
     */
    public static LibrarySpec fromJson(String json) {
        return new LibrarySpec((OpenUIObject) OpenUIValue.Companion.fromJson(json));
    }

    /**
     * Starts a new library. Add the root component's definition before building.
     *
     * @param root name of the root component, or {@code null} for a library without one. Then
     *             only a {@code root} statement is a program's entry (section 2.2 of the
     *             language spec).
     * @return a builder
     */
    public static Builder builder(String root) {
        return new Builder(object(root == null ? Map.of() : Map.of("root", root)));
    }

    /**
     * Starts a derived library. This spec stays unchanged. The derived one has no id unless
     * you set one.
     *
     * @return a builder seeded with this spec
     */
    public Builder extend() { return new Builder(with(spec, "id", null)); }

    /**
     * Returns the complete wire spec. Call {@code toJson()} on it to store the definition.
     *
     * @return the spec object
     */
    public OpenUIObject toSpec() { return spec; }

    /**
     * Returns the JSON Schema with named definitions and references.
     *
     * @return the schema object
     */
    public OpenUIObject schema() { return obj(spec, "schema"); }

    /**
     * Compiles the spec for a view. A {@code @Name(...)} call to a function this spec declares
     * evaluates to null until you give it an implementation with {@link #library(Map)}.
     *
     * @return the parser library
     */
    public Library library() { return library(Map.of()); }

    /**
     * Compiles the spec for a view, with implementations of the functions declared through
     * {@link Builder#function}. Each implementation receives the arguments keyed by the
     * function's param names, after defaults apply, and returns the result:
     *
     * <pre>{@code
     * Library library = spec.library(Map.of(
     *         "Double", args -> OpenUIValues.of(args.get("n").numberOrNull() * 2)));
     * }</pre>
     *
     * Functions must be pure and synchronous (§3.6): the view may call them on every frame.
     *
     * @param functions implementations keyed by function name
     * @return the parser library
     * @throws IllegalArgumentException if a key names no function this spec declares
     */
    public Library library(Map<String, ? extends OpenUIFunctionImpl> functions) {
        var declared = obj(obj(spec, "schema"), "functions").getKeys();
        for (String name : functions.keySet())
            if (!declared.contains(name)) throw new IllegalArgumentException("\"" + name
                    + "\" is not a declared function. Declare it with extend().function(name, call) first.");
        return Library.Companion.fromSpec(spec, functions);
    }

    /**
     * Generates a system prompt for a model you host.
     *
     * @return the prompt text
     */
    public String prompt() { return prompt(Map.of()); }

    /**
     * Generates a system prompt with options.
     *
     * @param options lang-core flags such as {@code bindings} and {@code toolCalls}, and
     *                {@code preamble}, {@code examples}, {@code additionalRules} and tool name lists
     * @return the prompt text
     */
    public String prompt(Map<String, ?> options) { return Prompts.local(spec, object(options)); }

    /**
     * Encodes the request config for OpenUI Cloud.
     *
     * @param library      the library, or {@code null} for the built-in chat library
     * @param options      the same options as {@link #prompt(Map)}
     * @param instructions extra instructions, or {@code null}
     * @return the encoded config
     */
    public static String cloudPrompt(LibrarySpec library, Map<String, ?> options, String instructions) {
        return Prompts.cloud(library == null ? null : library.spec, object(options), instructions);
    }

    /**
     * Builds a library from JSON Schema definitions. Property order is argument order.
     * A slot is a union of component references in {@code anyOf}, optionally under
     * {@code items}.
     */
    public static final class Builder {
        /** Names section 1.3 of the language spec reserves. Components must not use them. */
        private static final Set<String> RESERVED = reserved();
        /**
         * Section 1.3 of the language spec: identifiers, and the uppercase ones that name
         * components. prompt.md section 3.1 also requires an uppercase first letter for custom
         * function and action names, although {@code @name} parses in either case.
         */
        private static final java.util.regex.Pattern IDENTIFIER = java.util.regex.Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*"),
                COMPONENT_NAME = java.util.regex.Pattern.compile("[A-Z][a-zA-Z0-9_]*");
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

        /**
         * Sets a public version identifier.
         *
         * @param id the identifier
         * @return this builder
         */
        public Builder id(String id) { this.id = id; return this; }

        /**
         * Adds a component and allows it in the given slots.
         *
         * @param name       component name
         * @param definition JSON Schema object with ordered {@code properties}
         * @param targets    slots such as {@code "Card.children"}, or {@code "Card"} when the
         *                   parent has one slot
         * @return this builder
         * @throws IllegalArgumentException if the name is reserved or starts with {@code $}, is not
         *                                  a component name (an identifier with an uppercase first
         *                                  letter, section 1.3 of the language spec), or exists; use
         *                                  {@link #override}
         */
        public Builder add(String name, OpenUIObject definition, String... targets) {
            stateName("Component", name);
            if (RESERVED.contains(name))
                throw new IllegalArgumentException("Component \"" + name + "\" uses a reserved name. "
                        + "Keywords, Query, Mutation, Action and the built-in function and action names cannot name a component.");
            if (!COMPONENT_NAME.matcher(name).matches())
                throw new IllegalArgumentException("Component \"" + name + "\" is not a component name. "
                        + "It must be a letter A-Z followed by letters, digits or underscores.");
            if (components.putIfAbsent(name, definition) != null)
                throw new IllegalArgumentException("Component \"" + name + "\" already exists. Use override.");
            slots.put(name, List.of(targets));
            return this;
        }

        /**
         * Adds a component from plain Java data, as {@link #add(String, OpenUIObject, String...)}.
         * Property order is argument order, so build ordered maps, such as {@code LinkedHashMap},
         * or use {@link OpenUIValues#object(String)} with JSON text.
         *
         * @param name       component name
         * @param definition the JSON Schema object as nested {@code Map}s and {@code List}s
         * @param targets    slots such as {@code "Card.children"}
         * @return this builder
         * @throws IllegalArgumentException as {@link #add(String, OpenUIObject, String...)} does
         */
        public Builder add(String name, Map<String, ?> definition, String... targets) {
            return add(name, data(definition), targets);
        }

        /**
         * Replaces a definition. References to it resolve by name.
         *
         * @param name       existing component name
         * @param definition the new JSON Schema object
         * @return this builder
         */
        public Builder override(String name, OpenUIObject definition) {
            if (!components.containsKey(name)) throw new IllegalArgumentException("Cannot override \"" + name + "\"");
            if (!overridden.add(name)) throw new IllegalArgumentException(name + " is overridden twice");
            components.put(name, definition);
            return this;
        }

        /**
         * Replaces a definition with one given as plain Java data. Use ordered maps.
         *
         * @param name       existing component name
         * @param definition the new JSON Schema object as nested {@code Map}s and {@code List}s
         * @return this builder
         */
        public Builder override(String name, Map<String, ?> definition) { return override(name, data(definition)); }

        /**
         * Removes components from every union and group when the library is built.
         *
         * @param names component names
         * @return this builder
         */
        public Builder remove(String... names) { removed.addAll(List.of(names)); return this; }

        /**
         * Adds a prompt group.
         *
         * @param group object with {@code name}, {@code components} and optional {@code notes}
         * @return this builder
         */
        public Builder group(OpenUIObject group) { groups.add(group); return this; }

        /**
         * Adds a prompt group given as plain Java data.
         *
         * @param group map with {@code name}, {@code components} and optional {@code notes}
         * @return this builder
         */
        public Builder group(Map<String, ?> group) { return group(data(group)); }

        /**
         * Declares a function the model may call in expressions. Pass its implementation to
         * {@link LibrarySpec#library(Map)}.
         *
         * @param name function name
         * @param call object with {@code params}, {@code description} and optional {@code returns}
         * @return this builder
         * @throws IllegalArgumentException if the name starts with {@code $}, is not an identifier
         *                                  (section 1.3 of the language spec) or does not start with
         *                                  an uppercase letter (section 3.1 of the prompt spec)
         */
        public Builder function(String name, OpenUIObject call) {
            stateName("Function", name);
            callName("Function", name);
            if (functions.putIfAbsent(name, call) != null) collision("Function", name);
            return this;
        }

        /**
         * Declares a function given as plain Java data. Param order is argument order, so use
         * ordered maps.
         *
         * @param name function name
         * @param call map with {@code params}, {@code description} and optional {@code returns}
         * @return this builder
         * @throws IllegalArgumentException as {@link #function(String, OpenUIObject)} does
         */
        public Builder function(String name, Map<String, ?> call) { return function(name, data(call)); }

        /**
         * Declares a custom action step. The view sends it to {@code setActionHandler(name, ...)}.
         *
         * @param name action name
         * @param call object with {@code params} and {@code description}
         * @return this builder
         * @throws IllegalArgumentException if the name starts with {@code $}, is not an identifier
         *                                  (section 1.3 of the language spec) or does not start with
         *                                  an uppercase letter (section 3.1 of the prompt spec)
         */
        public Builder action(String name, OpenUIObject call) {
            stateName("Action", name);
            callName("Action", name);
            if (actions.putIfAbsent(name, call) != null) collision("Action", name);
            return this;
        }

        /**
         * Declares a custom action given as plain Java data. Param order is argument order, so
         * use ordered maps.
         *
         * @param name action name
         * @param call map with {@code params} and {@code description}
         * @return this builder
         * @throws IllegalArgumentException as {@link #action(String, OpenUIObject)} does
         */
        public Builder action(String name, Map<String, ?> call) { return action(name, data(call)); }

        private static OpenUIObject data(Map<String, ?> value) {
            if (!(OpenUIValues.of(Objects.requireNonNull(value)) instanceof OpenUIObject object))
                throw new IllegalArgumentException("Expected a JSON object");
            return object;
        }

        private static Set<String> reserved() {
            var names = new HashSet<>(OpenUISerializer.BUILTINS);
            names.addAll(List.of("true", "false", "null", "Query", "Mutation", "Action"));
            return Set.copyOf(names);
        }

        // Section 1.3 reserves every $name for state variables.
        private static void stateName(String kind, String name) {
            if (name.startsWith("$")) throw new IllegalArgumentException(kind + " \"" + name
                    + "\" uses a reserved name. A name starting with $ is a state variable.");
        }

        // Section 1.3: a call is @ followed by an identifier. The name is declared without the @.
        // prompt.md section 3.1: custom function and action names start with an uppercase letter.
        private static void callName(String kind, String name) {
            if (!IDENTIFIER.matcher(name).matches()) throw new IllegalArgumentException(kind + " \"" + name
                    + "\" is not an identifier. Declare it without @, as a letter A-Z followed by"
                    + " letters, digits or underscores; the model calls it as @" + name.replaceFirst("^@", "") + "(...).");
            if (!COMPONENT_NAME.matcher(name).matches()) throw new IllegalArgumentException(kind + " \"" + name
                    + "\" must start with an uppercase letter, like the built-ins such as @Count.");
        }

        /**
         * prompt.md section 3.1: required props come before optional ones in positional order. A
         * required prop with a {@code default} counts as optional, so it may come last.
         */
        private static void propOrder(String name, OpenUIObject definition) {
            var props = obj(definition, "properties");
            var required = strings(definition, "required");
            String optional = null;
            for (String key : props.getKeys()) {
                boolean needed = required.contains(key) && obj(props, key).get("default") == null;
                if (!needed) {
                    if (optional == null) optional = key;
                } else if (optional != null) {
                    throw new IllegalArgumentException("Component \"" + name + "\": required prop \"" + key
                            + "\" comes after optional prop \"" + optional + "\". Required props come first in"
                            + " positional order; move it before \"" + optional + "\" or give it a default.");
                }
            }
        }

        private static void collision(String kind, String name) {
            throw new IllegalArgumentException(kind + " \"" + name + "\" collides with another call or component");
        }

        /**
         * Validates names and applies all slot changes together, including recursive references.
         *
         * @return the new spec
         * @throws IllegalArgumentException if a slot target does not exist or loses its only type, an
         *                                  added or overridden component puts a required prop after an
         *                                  optional one, or a component group names a component the
         *                                  library does not have (section 3.1 of the prompt spec)
         */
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
            for (String name : names) if (slots.containsKey(name) || overridden.contains(name)) propOrder(name, components.get(name));
            // §2.8 drops removed components from groups. Any other name a group lists must exist (§3.1).
            for (Object group : groups) {
                var entry = SpecValues.object(group);
                for (String name : strings(entry, "components"))
                    if (!names.contains(name) && !removed.contains(name))
                        throw new IllegalArgumentException("Component group \"" + str(entry, "name")
                                + "\" names \"" + name + "\", which is not a component of the library");
            }
            var result = with(base, "id", id);
            var claimed = new HashSet<>(names);
            claimed.addAll(RESERVED);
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
            for (String key : props.getKeys()) {
                var prop = obj(props, key);
                // Same marker as lang-core: a bindable prop accepts a $variable for two-way binding.
                String type = OpenUIValue.Companion.of(true).equals(prop.get("x-openui-binding"))
                        ? "$binding<" + type(prop) + ">" : type(prop);
                args.add(key + (required.contains(key) ? ": " : "?: ") + type);
            }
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
