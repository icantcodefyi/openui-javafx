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

    @Test void writesCustomActions() {
        roundTrip(Fixtures.LIBRARY, Fixtures.text(Fixtures.ROOT.resolve("actions/009-custom-action"), "input.oui"));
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
