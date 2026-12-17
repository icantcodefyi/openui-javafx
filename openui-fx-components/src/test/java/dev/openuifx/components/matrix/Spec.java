package dev.openuifx.components.matrix;

import com.openui.lang.OpenUIArray;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import dev.openuifx.ChatLibrary;
import dev.openuifx.StandardLibrary;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Props of every component as the bundled openui-lang 1.3.0 library JSON declares them:
 * {@code standard.json} for the 82 standard components and {@code chat.json} for the chat
 * library's own Card, TextContent, FollowUpBlock, FollowUpItem, SectionBlock and SectionItem.
 */
final class Spec {

    /** One prop or nested field, e.g. {@code variant} or {@code rows[].rightVariant}. */
    record Prop(String name, String type, boolean required, List<String> enums, boolean nested) {}

    /** One component: its signature, description and props in positional order. */
    record Component(String name, String library, String group, String signature, String description,
                     List<Prop> props) {
        List<Prop> topLevel() { return props.stream().filter(p -> !p.nested()).toList(); }
    }

    /** Components the chat registry renders with its own controls (see ChatComponents). */
    static final List<String> CHAT_RENDERERS = List.of(
            "Card", "TextContent", "FollowUpBlock", "FollowUpItem", "SectionBlock", "SectionItem");

    static final Map<String, Component> STANDARD = load("standard.json", "standard");
    /** Chat-library components that have their own renderer. */
    static final Map<String, Component> CHAT = chatOnly();

    private Spec() {}

    static List<Component> all() {
        List<Component> out = new ArrayList<>(STANDARD.values());
        out.addAll(CHAT.values());
        return out;
    }

    private static Map<String, Component> chatOnly() {
        Map<String, Component> chat = load("chat.json", "chat");
        Map<String, Component> out = new LinkedHashMap<>();
        for (String name : CHAT_RENDERERS) out.put(name, Objects.requireNonNull(chat.get(name), name));
        return out;
    }

    private static Map<String, Component> load(String resource, String library) {
        OpenUIObject root = (OpenUIObject) OpenUIValue.Companion.fromJson(read(resource));
        OpenUIObject components = (OpenUIObject) root.get("components");
        OpenUIObject defs = (OpenUIObject) ((OpenUIObject) root.get("schema")).get("$defs");
        Map<String, String> groups = new LinkedHashMap<>();
        for (OpenUIValue g : ((OpenUIArray) root.get("componentGroups")).getItems()) {
            OpenUIObject group = (OpenUIObject) g;
            for (OpenUIValue c : ((OpenUIArray) group.get("components")).getItems()) {
                groups.putIfAbsent(c.stringOrNull(), group.get("name").stringOrNull());
            }
        }
        Map<String, Component> out = new LinkedHashMap<>();
        for (String name : components.getKeys()) {
            OpenUIObject entry = (OpenUIObject) components.get(name);
            OpenUIObject def = (OpenUIObject) defs.get(name);
            List<Prop> props = new ArrayList<>();
            collect(def, "", false, props);
            out.put(name, new Component(name, library, groups.getOrDefault(name, ""),
                    entry.get("signature").stringOrNull(),
                    Objects.requireNonNullElse(entry.get("description").stringOrNull(), ""),
                    List.copyOf(props)));
        }
        return out;
    }

    private static void collect(OpenUIObject def, String prefix, boolean nested, List<Prop> out) {
        if (!(def.get("properties") instanceof OpenUIObject properties)) return;
        List<String> required = def.get("required") instanceof OpenUIArray r
                ? r.getItems().stream().map(OpenUIValue::stringOrNull).toList() : List.of();
        for (String key : properties.getKeys()) {
            OpenUIObject schema = (OpenUIObject) properties.get(key);
            String name = prefix + key;
            out.add(new Prop(name, describe(schema), required.contains(key), enums(schema), nested));
            // Expand inline object shapes (EntityList rows, trends, gallery images, footers),
            // but not form rules: those are validation options, covered by one rules case.
            if (key.equals("rules")) continue;
            OpenUIObject shape = inlineObject(schema);
            if (shape != null) collect(shape, name + (isArray(schema) ? "[]." : "."), true, out);
        }
    }

    private static boolean isArray(OpenUIObject schema) {
        return "array".equals(str(schema, "type"));
    }

    private static OpenUIObject inlineObject(OpenUIObject schema) {
        OpenUIObject target = isArray(schema) && schema.get("items") instanceof OpenUIObject items ? items : schema;
        if ("object".equals(str(target, "type")) && target.get("properties") instanceof OpenUIObject) return target;
        return null;
    }

    private static List<String> enums(OpenUIObject schema) {
        if (schema.get("enum") instanceof OpenUIArray values) {
            return values.getItems().stream().map(OpenUIValue::stringOrNull).toList();
        }
        return List.of();
    }

    /** Short TypeScript-like type, as the library signature writes it. */
    static String describe(OpenUIObject schema) {
        if (schema.get("$ref") != null) {
            String ref = str(schema, "$ref");
            return ref.substring(ref.lastIndexOf('/') + 1);
        }
        if (schema.get("anyOf") instanceof OpenUIArray any) {
            List<String> parts = any.getItems().stream().map(v -> describe((OpenUIObject) v)).toList();
            return parts.size() > 4 ? "component" : String.join(" | ", parts);
        }
        if (schema.get("enum") instanceof OpenUIArray values) {
            return values.getItems().stream().map(v -> "\"" + v.stringOrNull() + "\"")
                    .collect(Collectors.joining(" | "));
        }
        if (schema.get("type") instanceof OpenUIArray types) {
            return types.getItems().stream().map(OpenUIValue::stringOrNull).collect(Collectors.joining(" | "));
        }
        String type = str(schema, "type");
        if (type == null) return "any";
        return switch (type) {
            case "array" -> {
                String item = schema.get("items") instanceof OpenUIObject items ? describe(items) : "any";
                yield (item.contains(" | ") ? "(" + item + ")" : item) + "[]";
            }
            case "object" -> schema.get("additionalProperties") instanceof OpenUIObject values
                    && schema.get("properties") == null
                    ? "Record<string, " + describe(values) + ">" : "object";
            default -> type;
        };
    }

    private static String str(OpenUIObject o, String key) {
        OpenUIValue v = o.get(key);
        return v == null ? null : v.stringOrNull();
    }

    private static String read(String resource) {
        Class<?> anchor = resource.startsWith("chat") ? ChatLibrary.class : StandardLibrary.class;
        try (InputStream in = Objects.requireNonNull(anchor.getResourceAsStream(resource), resource)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
