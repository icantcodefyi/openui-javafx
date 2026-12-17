package dev.openuifx.adapter;

import java.util.*;
import java.util.function.Supplier;

/**
 * Random valid OpenUI Lang programs over the standard (or chat) library: forms with every
 * editable control, Tabs/Accordion/Modal/SectionBlock containers, $state bindings, @Each,
 * Query/Mutation, actions, forward references and redefinitions.
 */
final class FuzzProgram {
    /** A program and statements that redefine some of its names, for later pushes or patches. */
    record Generated(String text, List<String> redefinitions) {}

    private record Statement(String name, String source, Supplier<String> remake) {}

    static final String[] TEXT = {
            "Plain text", "Quote \" inside", "Back\\slash", "Line\nbreak", "Tab\tstop", "Café crème",
            "Rocket 🚀 launch", "日本語テキスト", "Price $12.50",
            "{braces} [brackets] (parens)", "a, b, c", "Coder 👩‍💻 here", "100% done",
            "@NotAnAction(x)", "root = Stack([])", "", " ", "Ends with backslash \\", " nbsp", "\"\""
    };
    private static final String[] WORDS = {"name", "email", "notes", "cabin", "date", "budget", "seats", "plan",
            "tags", "city", "pass", "phone", "secret", "query", "amount", "role"};
    private static final String[] URLS = {"https://example.com", "https://example.com/path?q=1&r=two",
            "http://example.org/a%20b#frag", "https://example.com/été", "https://sub.example.com:8443/x"};

    private final Random random;
    private final boolean chat;
    private final List<Statement> statements = new ArrayList<>();
    private final Map<String, String> declarations = new LinkedHashMap<>();
    private final Set<String> used = new HashSet<>();
    private final List<String> queries = new ArrayList<>();
    private final List<String> mutations = new ArrayList<>();
    private int counter;

    private FuzzProgram(Random random, boolean chat) {
        this.random = random;
        this.chat = chat;
    }

    static Generated generate(Random random, boolean chat) {
        return new FuzzProgram(random, chat).build();
    }

    private Generated build() {
        int sections = 1 + random.nextInt(4);
        var children = new ArrayList<String>();
        for (int i = 0; i < sections; i++) children.add(hoist("s", this::section));
        String root = chat ? "Card(" + list(children) + ")"
                : "Stack(" + list(children) + (random.nextBoolean() ? ", \"column\", \"m\"" : "") + ")";
        var all = new ArrayList<String>();
        var body = new ArrayList<String>();
        for (var s : statements) body.add(s.name + " = " + s.source);
        declarations.forEach((name, value) -> body.add(random.nextInt(body.size() + 1), name + " = " + value));
        if (random.nextInt(10) < 7) {
            all.add("root = " + root);
            // Mostly forward references, some backward.
            if (random.nextInt(3) == 0) Collections.shuffle(body, random);
            all.addAll(body);
        } else {
            Collections.shuffle(body, random);
            all.addAll(body);
            all.add(random.nextInt(all.size() + 1), "root = " + root);
        }
        var redefinitions = new ArrayList<String>();
        int count = random.nextInt(4) == 0 ? 1 + random.nextInt(3) : 0;
        for (int i = 0; i < count && !statements.isEmpty(); i++) {
            var s = statements.get(random.nextInt(statements.size()));
            redefinitions.add(s.name + " = " + s.remake.get());
        }
        if (random.nextInt(8) == 0 && !declarations.isEmpty()) {
            var names = new ArrayList<>(declarations.keySet());
            String name = names.get(random.nextInt(names.size()));
            redefinitions.add(name + " = " + value(declarations.get(name)));
        }
        return new Generated(String.join("\n", all) + (random.nextBoolean() ? "\n" : ""), redefinitions);
    }

    private String hoist(String prefix, Supplier<String> make) {
        if (random.nextInt(10) < 4) return make.get();
        String name = prefix + (++counter);
        statements.add(new Statement(name, make.get(), make));
        return name;
    }

    private String section() {
        int kind = random.nextInt(chat ? 7 : 8);
        return switch (kind) {
            case 0, 1 -> form();
            case 2 -> tabs();
            case 3 -> accordion();
            case 4 -> chat ? sections() : card();
            case 5 -> content();
            case 6 -> chat ? card() : modal();
            default -> random.nextBoolean() ? each() : buttons();
        };
    }

    private String card() {
        var children = new ArrayList<String>();
        int n = 1 + random.nextInt(3);
        for (int i = 0; i < n; i++) children.add(random.nextBoolean() ? hoist("f", this::form) : content());
        return "Card(" + list(children) + ")";
    }

    private String tabs() {
        var items = new ArrayList<String>();
        int n = 1 + random.nextInt(3);
        for (int i = 0; i < n; i++) {
            String value = "t" + (++counter);
            String trigger = text();
            items.add(hoist("tab", () -> "TabItem(" + lit(value) + ", " + lit(trigger) + ", " + panel() + ")"));
        }
        return "Tabs(" + list(items) + ")";
    }

    private String accordion() {
        var items = new ArrayList<String>();
        int n = 1 + random.nextInt(3);
        for (int i = 0; i < n; i++) {
            String value = "a" + (++counter);
            String trigger = text();
            items.add(hoist("acc", () -> "AccordionItem(" + lit(value) + ", " + lit(trigger) + ", " + panel() + ")"));
        }
        return "Accordion(" + list(items) + ")";
    }

    private String sections() {
        var items = new ArrayList<String>();
        int n = 1 + random.nextInt(3);
        for (int i = 0; i < n; i++) {
            String value = "sec" + (++counter);
            String trigger = text();
            items.add(hoist("sec", () -> "SectionItem(" + lit(value) + ", " + lit(trigger) + ", " + panel() + ")"));
        }
        return "SectionBlock(" + list(items) + (random.nextBoolean() ? ", " + random.nextBoolean() : "") + ")";
    }

    private String modal() {
        String open = "$open" + (++counter);
        declarations.put(open, random.nextBoolean() ? "true" : "false");
        String modal = "Modal(" + lit(text()) + ", " + open + ", " + panel() + ")";
        String opener = "Buttons([Button(\"Open\", @Set(" + open + ", true))])";
        return "Stack(" + list(List.of(opener, hoist("m", () -> modal))) + ")";
    }

    private String panel() {
        var children = new ArrayList<String>();
        int n = 1 + random.nextInt(2);
        for (int i = 0; i < n; i++) children.add(random.nextInt(3) < 2 ? hoist("f", this::form) : content());
        return list(children);
    }

    private String content() {
        return switch (random.nextInt(8)) {
            case 0 -> "TextContent(" + lit(text()) + ")";
            case 1 -> "TextContent(" + expression() + ")";
            case 2 -> "CardHeader(" + lit(text()) + ", " + lit(text()) + ")";
            case 3 -> "Callout(\"info\", " + lit(text()) + ", " + lit(text()) + ")";
            case 4 -> buttons();
            case 5 -> each();
            case 6 -> "TextContent(" + query() + ")";
            default -> "Steps([StepsItem(" + lit(text()) + ", " + lit(text()) + ")])";
        };
    }

    private String expression() {
        String var = variable("string");
        return switch (random.nextInt(3)) {
            case 0 -> var;
            case 1 -> lit(text()) + " + " + var;
            default -> {
                String flag = variable("boolean");
                yield flag + " ? " + lit(text()) + " : " + var;
            }
        };
    }

    private String each() {
        String list;
        if (random.nextBoolean()) {
            String name = "$items" + (++counter);
            declarations.put(name, "[{name: " + lit(text()) + "}, {name: " + lit(text()) + "}]");
            list = name;
        } else {
            String q = "rows" + (++counter);
            statements.add(new Statement(q, "Query(\"list\", {}, [])", () -> "Query(\"list\", {limit: " + number() + "}, [])"));
            list = q;
        }
        String item = random.nextBoolean() ? "TextContent(it.name)" : "Button(it.name, @ToAssistant(it.name))";
        return "Stack(@Each(" + list + ", \"it\", " + item + "))";
    }

    private String query() {
        if (!queries.isEmpty() && random.nextBoolean()) return queries.get(random.nextInt(queries.size()));
        String name = "q" + (++counter);
        String var = variable("string");
        Supplier<String> make = () -> "Query(\"read\", {key: " + var + "}, " + lit(text()) + ")";
        statements.add(new Statement(name, make.get(), make));
        queries.add(name);
        return name;
    }

    private String mutation() {
        if (!mutations.isEmpty() && random.nextBoolean()) return mutations.get(random.nextInt(mutations.size()));
        String name = "m" + (++counter);
        String var = variable("string");
        Supplier<String> make = () -> "Mutation(\"save\", {value: " + var + (random.nextBoolean() ? "" : " + " + lit(text())) + "})";
        statements.add(new Statement(name, make.get(), make));
        mutations.add(name);
        return name;
    }

    private String buttons() {
        var items = new ArrayList<String>();
        int n = 1 + random.nextInt(3);
        for (int i = 0; i < n; i++) items.add(hoist("b", this::button));
        return "Buttons(" + list(items) + ")";
    }

    private String button() {
        String label = text().isBlank() ? "Go" : text();
        String action = action();
        var args = new ArrayList<String>(List.of(lit(label)));
        if (action != null) args.add(action);
        if (action != null && random.nextInt(4) == 0) args.add(lit(pick("primary", "secondary", "tertiary")));
        return "Button(" + String.join(", ", args) + ")";
    }

    private String action() {
        return switch (random.nextInt(7)) {
            case 0 -> null;
            case 1 -> "@ToAssistant(" + lit(text()) + ")";
            case 2 -> "@ToAssistant(" + lit(text()) + ", {id: " + number() + ", note: " + lit(text()) + "})";
            case 3 -> "@OpenUrl(" + lit(pick(URLS)) + ")";
            case 4 -> "@Run(" + mutation() + ")";
            default -> {
                var steps = new ArrayList<String>();
                int n = 1 + random.nextInt(3);
                for (int i = 0; i < n; i++) steps.add(switch (random.nextInt(6)) {
                    case 0 -> "@Set(" + variable("string") + ", " + lit(text()) + ")";
                    case 1 -> "@Reset(" + variable("string") + ")";
                    case 2 -> "@Run(" + mutation() + ")";
                    case 3 -> "@Run(" + query() + ")";
                    case 4 -> "@OpenUrl(" + lit(pick(URLS)) + ")";
                    default -> "@ToAssistant(" + lit(text()) + ")";
                });
                yield "Action(" + list(steps) + ")";
            }
        };
    }

    private String form() {
        String name = word() + (++counter);
        var controls = new ArrayList<String>();
        int n = 1 + random.nextInt(4);
        for (int i = 0; i < n; i++) {
            String label = text();
            String input = hoist("in", field());
            controls.add(hoist("fc", () -> "FormControl(" + lit(label) + ", " + input
                    + (random.nextInt(4) == 0 ? ", " + lit(text()) : "") + ")"));
        }
        String buttons = hoist("bs", this::buttons);
        return "Form(" + lit(name) + ", " + buttons + ", " + list(controls) + ")";
    }

    /** A field kind whose remakes keep the field name, so a redefinition changes the same field. */
    private Supplier<String> field() {
        String name = word() + (++counter);
        int kind = random.nextInt(11);
        String binding = random.nextInt(3) == 0 ? variable(switch (kind) {
            case 0, 1, 2, 3, 6 -> "string";
            case 5 -> "range";
            case 4 -> "date";
            default -> "map";
        }) : null;
        return () -> switch (kind) {
            case 0, 1 -> args("Input", lit(name), optional(lit(text())),
                    optional(lit(pick("text", "password", "password", "email", "number", "url"))), optional(rules()), binding);
            case 2 -> args("TextArea", lit(name), optional(lit(text())), optional(String.valueOf(2 + random.nextInt(4))),
                    optional(rules()), binding);
            case 3 -> args("Select", lit(name), items("SelectItem", 2), optional(lit(text())), optional(rules()), binding);
            case 4 -> args("DatePicker", lit(name), optional(lit(pick("single", "range"))), optional(rules()),
                    binding == null ? null : binding);
            case 5 -> args("Slider", lit(name), lit(pick("continuous", "discrete")), "0", "10",
                    optional("1"), optional("[" + random.nextInt(10) + "]"), optional(lit(text())), null, binding);
            case 6 -> args("RadioGroup", lit(name), items("RadioItem", 3), optional(lit("v0")), optional(rules()), binding);
            case 7 -> args("CheckBoxGroup", lit(name), items("CheckBoxItem", 4), null, binding);
            case 8 -> args("SwitchGroup", lit(name), items("SwitchItem", 4), optional(lit(pick("clear", "card", "sunk"))), binding);
            case 9 -> random.nextBoolean()
                    ? args("Chips", lit(name), optional(lit(pick("single", "multiple"))), items("ChipItem", 2))
                    : args("OptionCards", lit(name), optional(lit(pick("single", "multiple"))), items("OptionCard", 3));
            default -> args("EditableTable", lit(name),
                    "[{type: \"text\", key: \"k\", header: " + lit(text()) + "}, {type: \"number\", key: \"n\", header: \"N\"}]",
                    "[{id: \"r1\", values: [" + lit(text()) + ", " + number() + "]}]");
        };
    }

    /** Positional arguments. A null drops itself and everything after it, unless a later one is set. */
    private static String args(String type, String... values) {
        int last = values.length - 1;
        while (last >= 0 && values[last] == null) last--;
        var parts = new ArrayList<String>();
        for (int i = 0; i <= last; i++) parts.add(values[i] == null ? "null" : values[i]);
        return type + "(" + String.join(", ", parts) + ")";
    }

    private String optional(String value) { return random.nextInt(3) == 0 ? null : value; }

    private String items(String type, int arity) {
        var items = new ArrayList<String>();
        int n = 1 + random.nextInt(3);
        for (int i = 0; i < n; i++) {
            String value = "v" + i;
            items.add(switch (type) {
                case "SelectItem", "ChipItem" -> type + "(" + lit(value) + ", " + lit(text()) + ")";
                case "RadioItem" -> type + "(" + lit(text()) + ", " + lit(text()) + ", " + lit(value) + ")";
                case "OptionCard" -> type + "(" + lit(value) + ", " + lit(text()) + ", " + lit(text()) + ")";
                default -> type + "(" + lit(text()) + ", " + lit(text()) + ", " + lit(value) + ", " + random.nextBoolean() + ")";
            });
        }
        return list(items);
    }

    private String rules() {
        return switch (random.nextInt(4)) {
            case 0 -> "{required: true}";
            case 1 -> "{required: true, minLength: 2}";
            case 2 -> "{email: true}";
            default -> "{maxLength: " + (5 + random.nextInt(20)) + "}";
        };
    }

    /** A $variable, declared before or after use, or never. */
    private String variable(String shape) {
        String name = "$" + shape.charAt(0) + random.nextInt(4);
        if (used.add(name) && random.nextInt(4) != 0) declarations.put(name, switch (shape) {
            case "boolean" -> String.valueOf(random.nextBoolean());
            case "range" -> "[" + random.nextInt(10) + "]";
            case "date" -> "\"2026-0" + (1 + random.nextInt(9)) + "-1" + random.nextInt(10) + "\"";
            case "map" -> "{v0: true}";
            default -> lit(text());
        });
        return name;
    }

    private String value(String previous) {
        if (previous.startsWith("\"")) return lit(text());
        if (previous.equals("true") || previous.equals("false")) return String.valueOf(!previous.equals("true"));
        return previous;
    }

    private String number() {
        return switch (random.nextInt(5)) {
            case 0 -> String.valueOf(random.nextInt(1000));
            case 1 -> "-" + (1 + random.nextInt(50));
            case 2 -> random.nextInt(100) + "." + (10 + random.nextInt(90));
            case 3 -> "0." + random.nextInt(10);
            default -> String.valueOf(1000000 + random.nextInt(1000000));
        };
    }

    private String list(List<String> items) {
        // Some arrays span lines, as model output does.
        String separator = random.nextInt(5) == 0 ? ",\n  " : ", ";
        return "[" + String.join(separator, items) + "]";
    }

    private String word() { return WORDS[random.nextInt(WORDS.length)]; }
    private String text() { return TEXT[random.nextInt(TEXT.length)]; }

    @SafeVarargs
    private <T> T pick(T... options) { return options[random.nextInt(options.length)]; }

    /** OpenUI Lang string literal; some non-ASCII characters are written as \\u escapes. */
    String lit(String value) {
        var out = new StringBuilder("\"");
        boolean escapeUnicode = random.nextInt(3) == 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c > 0x7e && escapeUnicode) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }
}
