package dev.openuifx;

import com.openui.lang.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Writes OpenUI Lang source from an evaluated element or a lang-core JSON element tree.
 * A JSON tree keeps expressions and action calls. An evaluated element has lost them.
 *
 * <pre>{@code
 * String source = OpenUISerializer.serialize(spec.library(), root);
 * view.setText(source);
 * }</pre>
 */
public final class OpenUISerializer {
    private final Library library;
    private final Map<String, String> statements = new LinkedHashMap<>();
    static final Set<String> BUILTINS = Set.of("Count", "First", "Last", "Sum", "Avg",
            "Min", "Max", "Sort", "Filter", "Round", "Abs", "Floor", "Ceil", "Each", "Run",
            "ToAssistant", "OpenUrl", "Set", "Reset");
    private final Set<String> calls = new HashSet<>(BUILTINS);

    private OpenUISerializer(Library library) {
        this.library = library;
        var functions = dev.openuifx.adapter.LangInternals.functionSchemas(library);
        if (functions != null) calls.addAll(functions.getKeys());
        var actions = dev.openuifx.adapter.LangInternals.actionSchemas(library);
        if (actions != null) calls.addAll(actions.getKeys());
    }

    /**
     * Writes the root first, then named descendants in dependency order.
     *
     * @param library the library that defines the components
     * @param root    an evaluated element or a JSON element tree
     * @return OpenUI Lang source
     */
    public static String serialize(Library library, OpenUIValue root) {
        return serialize(library, root, OpenUIObject.Companion.getEmpty());
    }

    /**
     * Writes the program and appends a declaration for each non-null state value.
     *
     * @param library the library that defines the components
     * @param root    an evaluated element or a JSON element tree
     * @param state   values keyed by {@code $name}
     * @return OpenUI Lang source
     */
    public static String serialize(Library library, OpenUIValue root, OpenUIObject state) {
        var writer = new OpenUISerializer(library);
        String expression = writer.element(root, true);
        var lines = new StringJoiner("\n").add(expression);
        writer.statements.values().forEach(lines::add);
        for (String key : state.getKeys())
            if (!state.get(key).isNull()) lines.add(key + " = " + writer.value(state.get(key)));
        return lines.toString();
    }

    private static String text(OpenUIObject o, String key) {
        return o.get(key) == null ? null : o.get(key).stringOrNull();
    }

    private String element(OpenUIValue node, boolean root) {
        String type, id;
        OpenUIObject props;
        if (node instanceof OpenUIElement e) {
            type = e.getTypeName();
            id = e.getStatementId();
            props = e.getProps();
        } else if (node instanceof OpenUIObject o && "element".equals(text(o, "type"))
                && o.get("props") instanceof OpenUIObject p) {
            type = text(o, "typeName");
            id = text(o, "statementId");
            props = p;
        } else throw new IllegalArgumentException("Expected an OpenUI element");
        if (id == null || id.isEmpty()) id = root ? "root" : null;
        if (id != null && statements.containsKey(id)) return id;
        var args = new ArrayList<String>();
        var params = library.componentParams(type);
        if (params == null || !library.getComponentNames().contains(type)) {
            for (String key : props.getKeys()) args.add(value(props.get(key)));
        } else {
            for (var param : params) args.add(value(props.get(param.getName())));
            for (int i = args.size() - 1; i >= 0 && !params.get(i).getRequired()
                    && args.get(i).equals("null"); i--) args.remove(i);
        }
        String expr = type + "(" + String.join(", ", args) + ")";
        if (id == null) return expr;
        if (root) {
            statements.remove(id);
            return id + " = " + expr;
        }
        statements.putIfAbsent(id, id + " = " + expr);
        return id;
    }

    private String join(OpenUIArray a) {
        return a.getItems().stream().map(this::value).collect(Collectors.joining(", "));
    }

    private String value(OpenUIValue v) { return operand(v, 0); }

    private String operand(OpenUIValue v, int min) {
        if (v == null || v.isNull()) return "null";
        if (v instanceof OpenUIElement) return element(v, false);
        if (v instanceof OpenUIArray a) return "[" + join(a) + "]";
        if (!(v instanceof OpenUIObject o)) {
            if (v instanceof OpenUIActionPlanValue) throw new IllegalArgumentException("Use the unevaluated action expression");
            return v.toJson();
        }
        if ("element".equals(text(o, "type")) && o.get("props") instanceof OpenUIObject) return element(o, false);
        String kind = Objects.toString(text(o, "k"), "");
        String op = text(o, "op");
        int prec = switch (kind) {
            case "Ternary" -> 1;
            case "UnaryOp" -> 8;
            case "BinOp" -> switch (op) {
                case "||" -> 2;
                case "&&" -> 3;
                case "==", "!=" -> 4;
                case "<", ">", "<=", ">=" -> 5;
                case "+", "-" -> 6;
                default -> 7;
            };
            default -> 10;
        };
        String expr = switch (kind) {
            case "Null" -> "null";
            case "Str", "Num", "Bool" -> value(o.get("v"));
            case "StateRef", "RuntimeRef", "Ref", "Ph" -> text(o, "n");
            case "Arr" -> value(o.get("els"));
            case "Obj" -> {
                var pairs = new StringJoiner(", ", "{", "}");
                for (var item : ((OpenUIArray) o.get("entries")).getItems()) {
                    var pair = (OpenUIArray) item;
                    pairs.add(key(pair.get(0).stringOrNull()) + ": " + value(pair.get(1)));
                }
                yield pairs.toString();
            }
            case "BinOp" -> operand(o.get("left"), prec) + " " + op + " " + operand(o.get("right"), prec + 1);
            case "UnaryOp" -> op + operand(o.get("operand"), 8);
            case "Ternary" -> operand(o.get("cond"), 2) + " ? " + operand(o.get("then"), 2)
                    + " : " + operand(o.get("else"), 2);
            case "Member" -> operand(o.get("obj"), 9) + "." + text(o, "field");
            case "Index" -> operand(o.get("obj"), 9) + "[" + value(o.get("index")) + "]";
            case "Assign" -> text(o, "target") + " = " + value(o.get("value"));
            case "Comp" -> {
                String name = text(o, "name");
                yield (calls.contains(name) && !"Action".equals(name) ? "@" : "") + name + "(" + join((OpenUIArray) o.get("args")) + ")";
            }
            default -> o.getKeys().stream().map(k -> key(k) + ": " + value(o.get(k)))
                    .collect(Collectors.joining(", ", "{", "}"));
        };
        return prec < min ? "(" + expr + ")" : expr;
    }

    private static String key(String name) {
        return name.matches("[A-Za-z_$][A-Za-z0-9_$]*") ? name : OpenUIValue.Companion.of(name).toJson();
    }
}
