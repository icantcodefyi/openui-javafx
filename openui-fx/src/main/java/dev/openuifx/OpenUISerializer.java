package dev.openuifx;

import com.openui.lang.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Writes evaluated elements or lang-core JSON element trees (including expression nodes) as OpenUI Lang.
 *
 * <p>For an evaluated tree, parsing the output and evaluating it again gives an equal tree. The output
 * keeps what evaluation keeps:
 * <ul>
 *   <li>A two-way binding ({@code ReactiveAssign}) is written as its state variable, such as {@code $email}.</li>
 *   <li>An evaluated action plan is written as {@code Action([...])} with one call per step:
 *       {@code @ToAssistant}, {@code @OpenUrl}, {@code @Set}, {@code @Reset}, {@code @Run} and the library's
 *       custom actions. A step evaluation could not classify ({@code ActionStep.Unknown}) has no source form
 *       and throws {@link IllegalArgumentException}.</li>
 *   <li>Two different elements that share a statement id are both kept: the later one is written under a
 *       free name such as {@code item_2}. Elements that serialize identically share one statement.</li>
 * </ul>
 * Evaluated values do not keep the original expressions: {@code @Count(rows)} is written as the number it
 * gave. Serialize the lang-core JSON tree when the expressions matter.
 *
 * <pre>{@code
 * String source = OpenUISerializer.serialize(spec.library(), root);
 * view.setText(source);
 * }</pre>
 */
public final class OpenUISerializer {
    private final Library library;
    /** Statement text by name, children before the elements that use them. */
    private final Map<String, String> statements = new LinkedHashMap<>();
    /** Names in use, including the root's, which is written separately. */
    private final Set<String> names = new HashSet<>();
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
     * Writes the program and appends a declaration for each non-null {@code $name} value, after
     * the component statements (§9.2). Other keys, such as the form entries in
     * {@link OpenUIView#getState()}, are not state declarations and are skipped. Restore them
     * with {@link OpenUIView#setState}.
     *
     * @param library the library that defines the components
     * @param root    an evaluated element or a JSON element tree
     * @param state   values keyed by {@code $name}, such as {@code ParseResult.getStateDeclarations()}
     * @return OpenUI Lang source
     */
    public static String serialize(Library library, OpenUIValue root, OpenUIObject state) {
        var writer = new OpenUISerializer(library);
        String expression = writer.element(root, true);
        var lines = new StringJoiner("\n").add(expression);
        writer.statements.values().forEach(lines::add);
        for (String key : state.getKeys())
            if (key.startsWith("$") && !state.get(key).isNull()) lines.add(key + " = " + writer.value(state.get(key)));
        return lines.toString();
    }

    /**
     * As {@link #serialize(Library, OpenUIValue, OpenUIObject)}, for JSON-compatible values such
     * as {@code view.getState()}.
     *
     * @param library the library that defines the components
     * @param root    an evaluated element or a JSON element tree
     * @param state   values keyed by {@code $name}; other keys are skipped
     * @return OpenUI Lang source
     */
    public static String serialize(Library library, OpenUIValue root, Map<String, ?> state) {
        return serialize(library, root, (OpenUIObject) OpenUIValue.Companion.from(state));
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
        if (root) names.add(id);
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
        if (root) return id + " = " + expr;
        // The same statement written twice shares its name. A different element under a taken name gets
        // a free one, so neither is lost.
        for (int n = 1; ; n++) {
            String name = n == 1 ? id : id + "_" + n;
            String statement = name + " = " + expr;
            if (statement.equals(statements.get(name))) return name;
            if (names.add(name)) {
                statements.put(name, statement);
                return name;
            }
        }
    }

    private String join(OpenUIArray a) {
        return a.getItems().stream().map(this::value).collect(Collectors.joining(", "));
    }

    private String join(List<String> args) {
        return String.join(", ", args);
    }

    private String value(OpenUIValue v) { return operand(v, 0); }

    private String plan(OpenUIActionPlanValue plan) {
        var steps = new ArrayList<String>();
        for (ActionStep step : plan.getSteps()) steps.add(step(step));
        return "Action([" + join(steps) + "])";
    }

    private String step(ActionStep step) {
        if (step instanceof ActionStep.ContinueConversation c) {
            String message = value(OpenUIValue.Companion.of(c.getMessage()));
            return c.getContext() == null || c.getContext().isNull() ? "@ToAssistant(" + message + ")"
                    : "@ToAssistant(" + message + ", " + value(c.getContext()) + ")";
        }
        if (step instanceof ActionStep.OpenUrl o) return "@OpenUrl(" + value(OpenUIValue.Companion.of(o.getUrl())) + ")";
        if (step instanceof ActionStep.SetState s)
            return "@Set(" + s.getTarget() + ", " + value(AstData.INSTANCE.toData(s.getValueAst())) + ")";
        if (step instanceof ActionStep.Reset r) return "@Reset(" + join(r.getTargets()) + ")";
        if (step instanceof ActionStep.Run r) return "@Run(" + r.getStatementId() + ")";
        if (step instanceof ActionStep.Custom c) return "@" + c.getName() + "(" + customArgs(c) + ")";
        throw new IllegalArgumentException("An action step without a source form cannot be serialized: " + step);
    }

    /** Custom action arguments in the order of the action's declared params, trailing nulls trimmed. */
    private String customArgs(ActionStep.Custom step) {
        var order = new ArrayList<String>();
        var schemas = dev.openuifx.adapter.LangInternals.actionSchemas(library);
        if (schemas != null && schemas.get(step.getName()) instanceof OpenUIObject schema
                && schema.get("params") instanceof OpenUIObject params
                && params.get("properties") instanceof OpenUIObject properties) order.addAll(properties.getKeys());
        for (String key : step.getParams().getKeys()) if (!order.contains(key)) order.add(key);
        var args = new ArrayList<String>();
        for (String key : order) args.add(value(step.getParams().get(key)));
        while (!args.isEmpty() && args.get(args.size() - 1).equals("null")) args.remove(args.size() - 1);
        return join(args);
    }

    private String operand(OpenUIValue v, int min) {
        if (v == null || v.isNull()) return "null";
        if (v instanceof OpenUIElement) return element(v, false);
        if (v instanceof OpenUIArray a) return "[" + join(a) + "]";
        if (v instanceof ReactiveAssign r) return r.getTarget();
        if (v instanceof OpenUIActionPlanValue p) return plan(p);
        if (!(v instanceof OpenUIObject o)) return v.toJson();
        if ("element".equals(text(o, "type")) && o.get("props") instanceof OpenUIObject) return element(o, false);
        if ("assign".equals(text(o, "__reactive")) && text(o, "target") != null) return text(o, "target");
        String kind = Objects.toString(text(o, "k"), "");
        String op = text(o, "op");
        int prec = switch (kind) {
            case "Assign" -> 0;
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
            case "UnaryOp" -> {
                String inner = operand(o.get("operand"), 8);
                // A - before a digit lexes as part of the number (§1.3): -5 is Num(-5), not -(5).
                yield op + ("-".equals(op) && !inner.isEmpty() && Character.isDigit(inner.charAt(0))
                        ? "(" + inner + ")" : inner);
            }
            case "Ternary" -> operand(o.get("cond"), 2) + " ? " + operand(o.get("then"), 2)
                    + " : " + operand(o.get("else"), 2);
            case "Member" -> operand(o.get("obj"), 9) + "." + key(text(o, "field"));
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

    /**
     * An object key or member field (§1.5). Only a name is written bare: a keyword reads as the
     * key {@code ?}, {@code $} starts a state reference, and digits lex as a number that swallows
     * a following field, so {@code m.0.1} is the one field {@code 0.1}. Anything else is quoted.
     */
    private static String key(String name) {
        return name.matches("[A-Za-z_][A-Za-z0-9_]*") && !KEYWORDS.contains(name) ? name
                : OpenUIValue.Companion.of(name).toJson();
    }

    private static final Set<String> KEYWORDS = Set.of("true", "false", "null");
}
