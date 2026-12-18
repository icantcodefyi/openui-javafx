package dev.openuifx.adapter;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

/** Serialize an evaluated tree, parse and evaluate the output: the tree must come back equal. */
class SerializerRoundTripTest {
    private static final Library STANDARD = StandardLibrary.load();

    private static EvaluationContext context(ParseResult parsed) {
        return new EvaluationContext(parsed.getStateDeclarations(), Map.of(), Map.of(),
                error -> kotlin.Unit.INSTANCE, null);
    }

    private static OpenUIElement evaluate(Library library, String source) {
        var parsed = library.parse(source);
        return parsed.evaluateRoot(context(parsed));
    }

    private static String serialize(Library library, String source) {
        var parsed = library.parse(source);
        return OpenUISerializer.serialize(library, parsed.evaluateRoot(context(parsed)), parsed.getStateDeclarations());
    }

    /**
     * Queries and mutations live outside the element tree, so the serializer does not write them; the
     * check carries their statements over from the source.
     */
    private static String programStatements(Library library, String source) {
        var parsed = library.parse(source);
        var ids = new HashSet<String>();
        parsed.getQueryStatements().forEach(q -> ids.add(q.getStatementId()));
        parsed.getMutationStatements().forEach(m -> ids.add(m.getStatementId()));
        var out = new StringBuilder();
        var start = Pattern.compile("^([A-Za-z_$][A-Za-z0-9_]*)\\s*=");
        boolean keep = false;
        for (String line : source.split("\n")) {
            var m = start.matcher(line);
            if (m.find()) keep = ids.contains(m.group(1));
            if (keep) out.append('\n').append(line);
        }
        return out.toString();
    }

    // §9.2: only $ state declarations follow the component statements. A view's getState() also holds
    // form entries keyed by form name; written as "f = {...}" they would become orphan statements.
    @Test void viewStateWritesOnlyStateDeclarations() {
        var root = evaluate(STANDARD, "root = TextContent(\"x\")");
        var state = new LinkedHashMap<String, Object>();
        state.put("$count", 3);
        state.put("f", Map.of("name", Map.of("value", "Ada", "componentType", "input")));
        state.put("$unset", null);
        assertEquals("root = TextContent(\"x\")\n$count = 3", OpenUISerializer.serialize(STANDARD, root, state));
        assertEquals("root = TextContent(\"x\")\n$count = 3",
                OpenUISerializer.serialize(STANDARD, root, (OpenUIObject) OpenUIValue.Companion.from(state)));
    }

    private static void roundTrip(Library library, String source) {
        var first = evaluate(library, source);
        assertNotNull(first, source);
        var parsed = library.parse(source);
        String written = OpenUISerializer.serialize(library, first, parsed.getStateDeclarations());
        String again = written + programStatements(library, source);
        assertEquals(shape(first), shape(evaluate(library, again)), () -> "Wrote:\n" + again);
        assertEquals(declared(parsed), declared(library.parse(again)), again);
    }

    /** Declarations with a value: the serializer omits {@code $x = null}, as upstream does. */
    private static Map<String, OpenUIValue> declared(ParseResult parsed) {
        var state = parsed.getStateDeclarations();
        var out = new LinkedHashMap<String, OpenUIValue>();
        for (String key : state.getKeys()) if (!state.get(key).isNull()) out.put(key, state.get(key));
        return out;
    }

    /**
     * The tree without evaluation bookkeeping: whether props were computed, whether the source was still
     * streaming, and the component id, which follows where the source wrote an element. A null prop counts as
     * absent, since trailing optional nulls are not written. Statement ids stay, except the root's, which the
     * serializer names {@code root} when it had none.
     */
    private static Object shape(OpenUIElement root) {
        var tree = new LinkedHashMap<>(Fixtures.dict(Values.unwrap(OpenUIValue.Companion.fromJson(root.toJson()))));
        tree.remove("statementId");
        return strip(tree);
    }

    private static Object strip(Object value) {
        if (value instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<Object, Object>(map);
            if ("element".equals(copy.get("type"))) {
                copy.remove("partial");
                copy.remove("hasDynamicProps");
                copy.remove("componentId");
                var props = new LinkedHashMap<Object, Object>(Fixtures.dict(copy.get("props")));
                props.values().removeIf(Objects::isNull);
                copy.put("props", props);
            }
            copy.replaceAll((k, v) -> strip(v));
            return copy;
        }
        if (value instanceof List<?> list) return list.stream().map(SerializerRoundTripTest::strip).toList();
        return value;
    }

    @Test void writesATwoWayBindingAsItsStateVariable() {
        String source = "$email = \"a@b.com\"\nroot = Stack([inp])\ninp = Input(\"email\", \"Email\", \"email\", null, $email)";
        String written = serialize(STANDARD, source);
        assertEquals("root = Stack([inp])\ninp = Input(\"email\", \"Email\", \"email\", null, $email)\n$email = \"a@b.com\"",
                written);
        roundTrip(STANDARD, source);
    }

    @Test void quotesObjectKeysThatStartWithADollarSign() {
        String source = "$data = {\"$foo\": \"bar\", plain: 1}\nroot = TextContent(\"x\")";
        String written = serialize(STANDARD, source);
        assertTrue(written.contains("{\"$foo\": \"bar\", plain: 1}"), written);
        roundTrip(STANDARD, source);
    }

    @Test void keepsDifferentElementsThatShareAStatementId() {
        OpenUIObject first = (OpenUIObject) OpenUIValue.Companion.fromJson("{\"text\":\"First\"}");
        OpenUIObject second = (OpenUIObject) OpenUIValue.Companion.fromJson("{\"text\":\"Second\"}");
        var children = new OpenUIArray(List.of(
                new OpenUIElement("TextContent", first, "item", "item", false, false),
                new OpenUIElement("TextContent", second, "item", "item", false, false),
                new OpenUIElement("TextContent", first, "item", "item", false, false)));
        var root = new OpenUIElement("Stack", withChildren(children), "root", "root", false, false);
        String written = OpenUISerializer.serialize(STANDARD, root);
        assertEquals("root = Stack([item, item_2, item])\nitem = TextContent(\"First\")\nitem_2 = TextContent(\"Second\")",
                written);
        var texts = ((OpenUIArray) evaluate(STANDARD, written).getProps().get("children")).getItems().stream()
                .map(e -> ((OpenUIElement) e).getProps().get("text").stringOrNull()).toList();
        assertEquals(List.of("First", "Second", "First"), texts);
    }

    private static OpenUIObject withChildren(OpenUIArray children) {
        var json = "{\"children\":" + children.toJson() + "}";
        return (OpenUIObject) OpenUIValue.Companion.fromJson(json);
    }

    @Test void sharesARepeatedStatement() {
        String source = "root = Stack([item, item])\nitem = TextContent(\"First\")";
        assertEquals(source, serialize(STANDARD, source));
        roundTrip(STANDARD, source);
    }

    @Test void writesAnEvaluatedActionBackAsCalls() {
        String source = "root = Stack([Button(\"Go\", @ToAssistant(\"Go\"))])";
        assertEquals("root = Stack([Button(\"Go\", Action([@ToAssistant(\"Go\")]))])", serialize(STANDARD, source));
        roundTrip(STANDARD, source);
    }

    @Test void writesEveryBuiltInStep() {
        String source = "$n = 1\nq = Query(\"t\", {}, [])\nroot = Stack([Button(\"Go\", Action([@Set($n, $n + 1), "
                + "@Reset($n), @Run(q), @OpenUrl(\"https://x\"), @ToAssistant(\"m\", \"ctx\")]))])";
        String written = serialize(STANDARD, source);
        assertTrue(written.contains("Action([@Set($n, $n + 1), @Reset($n), @Run(q), @OpenUrl(\"https://x\"), "
                + "@ToAssistant(\"m\", \"ctx\")])"), written);
        roundTrip(STANDARD, source);
    }

    @Test void writesDataWithAKKeyAsAnObject() {
        String source = "root = Card([Button(\"Send\", @ToAssistant(\"go\", {k: \"Obj\", name: \"x\"}))])";
        assertEquals("root = Card([Button(\"Send\", Action([@ToAssistant(\"go\", {k: \"Obj\", name: \"x\"})]))])",
                serialize(STANDARD, source));
        roundTrip(STANDARD, source);
    }

    @Test void writesDataShapedLikeAnExpressionNodeAsAnObject() {
        String source = "root = Stack([TextContent(\"a\"), Button(\"b\", @ToAssistant(\"go\", "
                + "{k: \"Str\", v: \"oops\"})), Button(\"c\", @ToAssistant(\"go\", "
                + "{k: \"BinOp\", op: \"+\", left: 1, right: 2}))])";
        String written = serialize(STANDARD, source);
        assertTrue(written.contains("{k: \"Str\", v: \"oops\"}"), written);
        assertTrue(written.contains("{k: \"BinOp\", op: \"+\", left: 1, right: 2}"), written);
        roundTrip(STANDARD, source);
    }

    @Test void writesAnIncompleteNodeInAJsonTreeAsAnObject() {
        var tree = OpenUIValue.Companion.fromJson("{\"type\":\"element\",\"typeName\":\"TextContent\","
                + "\"statementId\":\"root\",\"props\":{\"text\":{\"k\":\"Obj\",\"name\":\"x\"}}}");
        assertEquals("root = TextContent({k: \"Obj\", name: \"x\"})", OpenUISerializer.serialize(STANDARD, tree));
    }

    @Test void writesCustomActions() {
        roundTrip(Fixtures.LIBRARY, Fixtures.text(Fixtures.ROOT.resolve("actions/009-custom-action"), "input.oui"));
    }

    /**
     * The expression the serializer writes for an expression node, read back from a prop of a
     * lang-core JSON element tree (an evaluated element holds values, not expression nodes).
     */
    private static String expression(OpenUIValue ast) {
        var element = OpenUIValue.Companion.fromJson("{\"type\":\"element\",\"typeName\":\"TextContent\","
                + "\"statementId\":\"root\",\"props\":{\"text\":" + ast.toJson() + "}}");
        String written = OpenUISerializer.serialize(STANDARD, element);
        String head = "root = TextContent(";
        assertTrue(written.startsWith(head) && written.endsWith(")"), written);
        return written.substring(head.length(), written.length() - 1);
    }

    /** The expression node lang-core keeps for {@code @Set}'s value, without what the parser derives. */
    private static OpenUIValue parsed(String expression) {
        var result = STANDARD.parse("$x = 0\nroot = Button(\"b\", Action([@Set($x, " + expression + ")]))");
        var root = result.evaluateRoot(context(result));
        assertNotNull(root, expression);
        var plan = (OpenUIActionPlanValue) root.getProps().get("action");
        var step = (ActionStep.SetState) plan.getSteps().get(0);
        return OpenUIValue.Companion.fromJson(AstData.INSTANCE.toData(step.getValueAst()).toJson()
                .replaceAll(",\"mappedProps\":\\{[^{}]*(\\{[^{}]*(\\{[^{}]*\\}[^{}]*)*\\}[^{}]*)*\\}", ""));
    }

    private static void assertRoundTrip(String source) {
        var ast = parsed(source);
        String written = expression(ast);
        assertEquals(ast.toJson(), parsed(written).toJson(), () -> source + " was written as " + written);
    }

    // §1.3 and §1.5: digits after a dot or a minus lex as a number, a keyword key reads as ?, and a
    // field or key that is not a name needs quotes.
    @Test void writesExpressionsThatParseBackToTheSameTree() {
        for (String source : List.of("(1).0", "(1).x", "- 5", "--5", "- -5", "-(5).x", "!-5", "$m.\"0\".\"1\"",
                "$m.0.1", "$m.\"x y\"", "$m.\"true\"", "$m.true", "{null: 1, \"true\": 2, \"a b\": 3, $k: 4, 7: 5}",
                "$a ? $b ? 1 : 2 : 3", "($a ? 1 : 2) ? 3 : 4", "1 - (2 - 3)", "-(1 + 2)", "$m[0][1]", "1e21",
                "\"a\\\"b\\n```c // d # e\"", "@Count([1, -2])", "@Round(1.25, 1)", "$m.0.x")) {
            assertRoundTrip(source);
        }
        assertEquals("1.\"0\"", expression(parsed("(1).0")));
        assertEquals("-(5)", expression(parsed("- 5")));
        assertEquals("$m.\"0\".\"1\"", expression(parsed("$m.\"0\".\"1\"")));
    }

    @Test void randomExpressionTreesParseBackToTheSameTree() {
        var random = new Random(20261218);
        for (int i = 0; i < 4000; i++) {
            var ast = randomExpression(random, 4);
            String written = expression(ast);
            assertEquals(ast.toJson(), parsed(written).toJson(), () -> ast.toJson() + " was written as " + written);
        }
    }

    private static final String[] FIELDS = {"x", "name", "_a1", "0", "12", "0.1", "x y", "?", "true", "null", "$k", "-1", ""};
    private static final String[] STRINGS = {"", "a", "say \"hi\"", "back\\slash", "line\nbreak", "tab\t", "é東京🚀",
            "```openui", "// not a comment", "# nor this", "\u2028"};
    private static final String[] BINARY = {"+", "-", "*", "/", "%", "==", "!=", "<", ">", "<=", ">=", "&&", "||"};

    private static OpenUIValue randomExpression(Random random, int depth) {
        String json = randomJson(random, depth);
        return OpenUIValue.Companion.fromJson(json);
    }

    private static String quote(String text) { return OpenUIValue.Companion.of(text).toJson(); }

    private static String randomJson(Random random, int depth) {
        int pick = depth <= 0 ? random.nextInt(6) : random.nextInt(14);
        return switch (pick) {
            case 0 -> "{\"k\":\"Num\",\"v\":" + OpenUIValue.Companion.of(switch (random.nextInt(6)) {
                case 0 -> (double) random.nextInt(100);
                case 1 -> -(double) random.nextInt(100) - 1;
                case 2 -> random.nextInt(1000) / 8.0;
                case 3 -> 1e21;
                case 4 -> -1.5e-7;
                default -> 0.0;
            }).toJson() + "}";
            case 1 -> "{\"k\":\"Str\",\"v\":" + quote(STRINGS[random.nextInt(STRINGS.length)]) + "}";
            case 2 -> "{\"k\":\"Bool\",\"v\":" + random.nextBoolean() + "}";
            case 3 -> "{\"k\":\"Null\"}";
            case 4 -> "{\"k\":\"StateRef\",\"n\":\"$" + (char) ('a' + random.nextInt(3)) + "\"}";
            case 5 -> "{\"k\":\"Ph\",\"n\":\"" + (char) ('m' + random.nextInt(3)) + "\"}";
            case 6, 7 -> "{\"k\":\"BinOp\",\"op\":\"" + BINARY[random.nextInt(BINARY.length)] + "\",\"left\":"
                    + randomJson(random, depth - 1) + ",\"right\":" + randomJson(random, depth - 1) + "}";
            case 8 -> "{\"k\":\"UnaryOp\",\"op\":\"" + (random.nextBoolean() ? "-" : "!") + "\",\"operand\":"
                    + randomJson(random, depth - 1) + "}";
            case 9 -> "{\"k\":\"Ternary\",\"cond\":" + randomJson(random, depth - 1) + ",\"then\":"
                    + randomJson(random, depth - 1) + ",\"else\":" + randomJson(random, depth - 1) + "}";
            case 10 -> "{\"k\":\"Member\",\"obj\":" + randomJson(random, depth - 1) + ",\"field\":"
                    + quote(FIELDS[random.nextInt(FIELDS.length)]) + "}";
            case 11 -> "{\"k\":\"Index\",\"obj\":" + randomJson(random, depth - 1) + ",\"index\":"
                    + randomJson(random, depth - 1) + "}";
            case 12 -> {
                var items = new StringJoiner(",", "[", "]");
                for (int i = random.nextInt(3); i > 0; i--) items.add(randomJson(random, depth - 1));
                yield "{\"k\":\"Arr\",\"els\":" + items + "}";
            }
            default -> {
                var entries = new StringJoiner(",", "[", "]");
                for (int i = random.nextInt(3); i > 0; i--)
                    entries.add("[" + quote(FIELDS[random.nextInt(FIELDS.length)].replace("$", "")) + ","
                            + randomJson(random, depth - 1) + "]");
                yield "{\"k\":\"Obj\",\"entries\":" + entries + "}";
            }
        };
    }

    @TestFactory Stream<DynamicTest> roundTripsTheExampleDemos() throws IOException {
        Path demos = Files.isDirectory(Path.of("../examples/src/main/resources/dev/openuifx/examples/demos"))
                ? Path.of("../examples/src/main/resources/dev/openuifx/examples/demos")
                : Path.of("examples/src/main/resources/dev/openuifx/examples/demos");
        try (var files = Files.list(demos)) {
            return files.sorted().toList().stream().map(file -> DynamicTest.dynamicTest(file.getFileName().toString(),
                    () -> roundTrip(STANDARD, Files.readString(file))));
        }
    }

    @TestFactory Stream<DynamicTest> roundTripsTheConformanceInputs() throws IOException {
        return Fixtures.folders().filter(dir -> Files.exists(dir.resolve("input.oui")) || Files.exists(dir.resolve("chunks.json")))
                .map(dir -> DynamicTest.dynamicTest(Fixtures.ROOT.relativize(dir).toString(), () -> {
                    String source = Fixtures.source(dir);
                    var parsed = Fixtures.LIBRARY.parse(source);
                    Assumptions.assumeTrue(parsed.evaluateRoot(context(parsed)) != null, "no root");
                    roundTrip(Fixtures.LIBRARY, source);
                }));
    }
}
