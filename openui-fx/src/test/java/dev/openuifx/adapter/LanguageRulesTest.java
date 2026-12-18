package dev.openuifx.adapter;

import com.openui.lang.EvaluationContext;
import com.openui.lang.OpenUIArray;
import dev.openuifx.StandardLibrary;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class LanguageRulesTest {
    private static Canonical canonical(String source) {
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        program.set(source);
        return new Canonical(program.result());
    }

    private static Object root(String source) { return canonical(source).root; }

    private static Object props(Object element) { return Fixtures.dict(element).get("props"); }

    @Test void referencedLiteralArgumentIsCheckedWhenParsing() {
        // Inherited from lang-core 1.3.0, Kotlin and TypeScript alike. §3.6 checks only literal arguments when
        // parsing and reports runtime-error for the rest, but the parser inlines x first and reports type-mismatch.
        // A change here after an upgrade means docs/spec-compatibility.md needs updating.
        var referenced = new Canonical(Fixtures.LIBRARY.parse("x = 5\nroot = Stack([Text(@Upper(x))])"));
        assertEquals(List.of("type-mismatch"), referenced.errors.stream().map(e -> e.get("code")).toList());
        var runtime = new Canonical(Fixtures.LIBRARY.parse("$n = 5\nroot = Stack([Text(@Upper($n))])"));
        assertEquals(List.of("runtime-error"), runtime.errors.stream().map(e -> e.get("code")).toList());
    }

    @Test void bareCallScanMatchesRegularExpression() {
        var names = com.openui.lang.Builtins.INSTANCE.getCALLS().keySet().stream()
                .filter(n -> !n.equals("Action")).toList();
        var regex = java.util.regex.Pattern.compile("(?<![@\\w])(?:" + String.join("|", names) + ")\\s*\\(");
        var samples = new ArrayList<>(List.of("", "(", "Sum(", " Sum (", "@Sum(", "xSum(", "Sum_(", "SumX(",
                "a = Sum\n\t(", "\"Count (\"", "Action(", "@Each(", "Each\u000B(", "Each\u00a0(", "_Sum(",
                "9Sum(", "(Sum)(", "Sum((", "root = Stack([Count(1)])", "Ma x(", "x(Max  ("));
        var random = new Random(7);
        String alphabet = "SumEachxCo@_ (\n\t9";
        for (int i = 0; i < 20_000; i++) {
            var text = new StringBuilder();
            int length = random.nextInt(14);
            for (int j = 0; j < length; j++) {
                text.append(random.nextInt(4) == 0 ? names.get(random.nextInt(names.size()))
                        : String.valueOf(alphabet.charAt(random.nextInt(alphabet.length()))));
            }
            samples.add(text.toString());
        }
        for (String sample : samples)
            assertEquals(regex.matcher(sample).find(), LanguageRules.hasBareCall(sample), sample);
    }

    @Test void bareBuiltinLosesArguments() {
        // §1.5 and §2.3: Count([1, 2]) is the unresolved reference Count, so only 9 should remain.
        var table = props(root("root = Table([Col(\"p\", [Count([1, 2]), 9])])"));
        var column = props(((List<?>) Fixtures.dict(table).get("columns")).get(0));
        assertEquals(List.of(9d), Fixtures.dict(column).get("data"));
    }

    @Test void countOmitsUnresolvedReferences() {
        // §2.3: with b unresolved, @Count([a, b]) is 1.
        var stack = props(root("root = Stack([TextContent(\"\" + @Count([a, b]))])\na = 1"));
        var text = props(((List<?>) Fixtures.dict(stack).get("children")).get(0));
        assertEquals("1", Fixtures.dict(text).get("text"));
    }

    private static String text(Object element) { return (String) Fixtures.dict(props(element)).get("text"); }

    @Test void countOmitsReferenceThatClosesCycle() {
        // §2.3: a reference that closes a cycle is unresolved at that point, so it is left out of a
        // computed array like a missing name. TypeScript lang-core 1.3.0 keeps it as null and counts 2.
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        program.set("root = TextContent(\"\" + (@Count([root,1])))");
        assertEquals("1", text(new Canonical(program.result()).root));
        assertEquals(List.of("root"), program.result().getMeta().getUnresolved());
        assertTrue(program.result().getMeta().getErrors().isEmpty());

        // Only the direct entry goes. A component holding it, and an explicit null, still count.
        assertEquals("1", text(root("root = TextContent(\"\" + @Count([root, 1]))")));
        assertEquals("2", text(root("root = TextContent(\"\" + @Count([root, null, 1]))")));
        assertEquals("2", text(root("root = TextContent(\"\" + @Count([Stack([root]), 1]))")));
        // Through a statement: a and root both close the cycle inside b.
        var stack = props(root("root = Stack([a])\na = TextContent(\"\" + @Count(b))\nb = [a, root, 2]"));
        assertEquals("1", text(((List<?>) Fixtures.dict(stack).get("children")).get(0)));

        // The same while streaming, before the end signal.
        var streaming = new Program(Catalog.forRenderer(StandardLibrary.load()));
        streaming.push("root = TextContent(\"\" + (@Count([root,1])))\n");
        assertEquals("1", text(new Canonical(streaming.result()).root));
    }

    @Test void onlyStatementsTheEntryReachesCloseACycleOnIt() {
        // §2.3: rendering starts at the entry, so only a statement it reaches can close a cycle on it.
        // An orphan that lists root neither changes the render nor makes root unresolved.
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        program.set("root = Card([TextContent(\"steps\")])\nunused = [root, 1]\n");
        assertEquals(List.of(), program.result().getMeta().getUnresolved());
        assertEquals(List.of("unused"), program.result().getMeta().getOrphaned());
        var card = props(new Canonical(program.result()).root);
        assertEquals("steps", text(((List<?>) Fixtures.dict(card).get("children")).get(0)));
        // The same orphan through a statement the entry does reach still closes the cycle there.
        var reached = new Program(Catalog.forRenderer(StandardLibrary.load()));
        reached.set("root = Stack([TextContent(\"\" + @Count(a))])\na = [root, 1]\n");
        // lang-core resolves root once more, so a closes the cycle inside it too.
        assertEquals(List.of("a", "root"), reached.result().getMeta().getUnresolved().stream().sorted().toList());
        var stack = props(new Canonical(reached.result()).root);
        assertEquals("1", text(((List<?>) Fixtures.dict(stack).get("children")).get(0)));
    }

    @Test void fallbackEntryClosesACycleLikeRoot() {
        // §2.2: with no root statement the first call to the library's root component (Stack) is the
        // entry, and §2.3 treats a reference to it the same way. TypeScript lang-core 1.3.0 counts 2.
        for (String source : List.of("page = Stack([TextContent(\"\" + @Count([page, 1]))])",
                "page = Stack([a])\na = TextContent(\"\" + @Count([page, 1]))")) {
            var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
            program.set(source);
            var stack = props(new Canonical(program.result()).root);
            assertEquals("1", text(((List<?>) Fixtures.dict(stack).get("children")).get(0)), source);
            assertTrue(program.result().getMeta().getUnresolved().contains("page"), source);
            // Streaming gives the same before the end signal.
            var streaming = new Program(Catalog.forRenderer(StandardLibrary.load()));
            streaming.push(source + "\n");
            var streamed = props(new Canonical(streaming.result()).root);
            assertEquals("1", text(((List<?>) Fixtures.dict(streamed).get("children")).get(0)), source);
        }
        // A name that is not the entry is an ordinary reference: page is an orphan here and root renders 2.
        var other = canonical("root = Stack([TextContent(\"\" + @Count(a))])\na = [page, 1]\npage = Stack([])");
        assertEquals("2", text(((List<?>) Fixtures.dict(props(other.root)).get("children")).get(0)));
    }

    // §3.1: in an expression a component instance acts like an object whose member access gives null.
    // Kotlin and TypeScript lang-core 1.3.0 evaluate the call to an element object {type: "element",
    // typeName, props} and read its fields, giving foo and element (docs/spec-compatibility.md).
    @Test void memberAccessOnAComponentIsNull() {
        for (var c : List.of(
                List.of("root = TextContent(\"v=\" + TextContent(\"foo\").props.text)", "v="),
                List.of("root = TextContent(\"v=\" + TextContent(\"foo\").type)", "v="),
                List.of("root = TextContent(\"v=\" + TextContent(\"foo\")[\"props\"])", "v="),
                List.of("root = TextContent(\"v=\" + (TextContent(\"foo\").props == null))", "v=true"),
                // Through references, and a ternary whose branches are both components.
                List.of("t = TextContent(\"foo\")\nroot = TextContent(\"v=\" + t.props.text)", "v="),
                List.of("root = TextContent(\"v=\" + u.typeName)\nu = t\nt = Card([])", "v="),
                List.of("$f = true\nroot = TextContent(\"v=\" + ($f ? Card([]) : Stack([])).type)", "v="),
                // Data is still read: an object, and a ternary that may give one.
                List.of("root = TextContent(\"v=\" + o.props.text)\no = {props: {text: \"foo\"}}", "v=foo"),
                List.of("$f = false\nroot = TextContent(\"v=\" + ($f ? Card([]) : {type: \"x\"}).type)", "v=x"),
                // A component that reaches the access only at run time gives null there too.
                List.of("root = TextContent(\"v=\" + @First([Card([])]).type)", "v="),
                List.of("items = [TextContent(\"secret\")]\nroot = TextContent(\"v=\" + items[0].props.text)", "v="),
                List.of("$f = true\nc = $f ? Card([]) : \"x\"\nroot = TextContent(\"v=\" + c.type)", "v="),
                List.of("$f = false\nc = $f ? Card([]) : \"xyz\"\nroot = TextContent(\"v=\" + c.length)", "v=3"),
                List.of("t = {c: Card([]), n: \"foo\"}\nroot = TextContent(\"v=\" + t.c.type + t.n)", "v=foo"),
                List.of("root = TextContent(\"v=\" + @Each([1], \"i\", Card([]))[0].type)", "v="),
                // A list of components and an object holding one are still read.
                List.of("items = [TextContent(\"a\"), 1]\nroot = TextContent(\"v=\" + @Count(items) + items[1])", "v=21"))) {
            var result = canonical(c.get(0));
            assertEquals(c.get(1), text(result.root), c.get(0));
            assertEquals(List.of(), result.errors, c.get(0));
            assertEquals(List.of(), result.result.getMeta().getOrphaned(), c.get(0));
        }
        // The object is still lowered: an unknown component in it reports, and a loop variable is not a statement.
        var unknown = canonical("root = TextContent(\"v=\" + Fancy(\"x\").props)");
        assertEquals("v=", text(unknown.root));
        assertEquals(List.of("unknown-component"), codes(unknown));
        var loop = canonical("t = TextContent(\"foo\")\nroot = Stack(@Each([{t: 1}], \"t\", TextContent(\"\" + t.t)))");
        assertEquals("1", text(((List<?>) Fixtures.dict(props(loop.root)).get("children")).get(0)));
    }

    @Test void componentValueScanSkipsOnlyProgramsWithoutEither() {
        // Programs the scan rejects have no member access and no array in a computed position, so the
        // rules for component values cannot change them.
        for (String source : List.of("x.y", "x [0]", "A().b", "A() [0]", "[1].length", "@Count([A()])", "\"\" + [A()]",
                "[A()] == 1", "!x ? [A()] : 1", "x = [1]\ny = -2"))
            assertTrue(LanguageRules.mayUseComponentValues(source), source);
        for (String source : List.of("", "root = Stack([TextContent(\"a\")])", "root = TextContent(\"Total \" + 1.5)",
                "x = 1.5", "x = [1, 2]", "root = Card([])"))
            assertFalse(LanguageRules.mayUseComponentValues(source), source);
    }

    @Test void memberAccessFollowsARedefinitionWhileStreaming() {
        // The rewrite of root is reused for each chunk only while t keeps the same definition.
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()), false);
        program.push("root = TextContent(\"v=\" + t.type)\nt = {type: \"data\"}\n");
        assertEquals("v=data", text(new Canonical(program.result()).root));
        program.push("t = TextContent(\"foo\")\n");
        assertEquals("v=", text(new Canonical(program.result()).root));
        program.push("x = 1\n");
        assertEquals("v=", text(new Canonical(program.result()).root));
        program.push("t = {type: \"again\"}\n");
        assertEquals("v=again", text(new Canonical(program.result()).root));
    }

    // Inherited from lang-core 1.3.0. The evaluator joins a number into a string with its own numToStr, which
    // prints 2^-24 with 17 digits where JavaScript prints the shortest 16. A number the view prints itself, such
    // as a number child, takes the JavaScript form (OpenUIValues.text).
    @Test void stringConcatenationPrintsNumbersWithLangCoreDigits() {
        assertEquals("5.9604644775390625e-8", text(root("root = TextContent(\"\" + 1 / 16777216)")));
        assertEquals("5.960464477539063e-8", Values.text(1 / 16777216d));
    }

    @Test void computedArraysKeepUnknownComponentsAsTheReferenceDoes() {
        // TypeScript lang-core 1.3.0 and react-lang 1.3.0 give 2. §8.4 keeps an unknown component in a
        // computed expression for its error, and an explicit null is kept (docs/spec-compatibility.md).
        var unknown = canonical("root = TextContent(\"\" + (@Count([Unknown(),null])))");
        assertEquals("2", text(unknown.root));
        assertEquals(List.of(Map.of("source", "parser", "code", "unknown-component", "statementId", "root",
                "component", "Unknown")), unknown.errors.stream().map(e -> {
                    var fields = new HashMap<>(e);
                    fields.values().removeIf(Objects::isNull);
                    return fields;
                }).toList());
    }

    // §8.4: inside arrays, invalid components are left out in computed expressions too, with the error a
    // value position reports. Kotlin and TypeScript lang-core 1.3.0 check a component's props only in a
    // value position, so they count each of these as 2 with no error (docs/spec-compatibility.md).
    @Test void invalidComponentInAComputedArrayIsLeftOut() {
        var library = Catalog.forRenderer(StandardLibrary.load());
        for (var c : List.of(
                List.of("TextContent(42)", "type-mismatch"),
                List.of("TextContent()", "missing-required"),
                List.of("TextContent(null)", "null-required"),
                List.of("TextContent(x)", "type-mismatch"))) {
            String item = c.get(0);
            String data = item.endsWith("(x)") ? "\nx = 42" : "";
            for (String expression : List.of("@Count([" + item + ",1])", "[" + item + ", 1].length",
                    "@Count(true ? [" + item + ", 1] : [])", "@Count(@First([[" + item + ", 1]]))")) {
                var computed = canonical("root = TextContent(\"\" + (" + expression + "))" + data);
                assertEquals("1", text(computed.root), expression);
                assertEquals(List.of(c.get(1)), codes(computed), expression);
                // The error is the one a value position reports for the same call.
                var parsed = library.parse("root = Stack([" + item + "])" + data).getMeta().getErrors();
                assertEquals(parsed, computed.result.getMeta().getErrors(), expression);
                assertEquals(List.of(), computed.result.getMeta().getOrphaned(), expression);
            }
        }
        // A valid component is kept, and so are components in a children slot.
        for (var c : List.of(
                List.of("root = TextContent(\"\" + @Count([TextContent(\"ok\"), 1]))", "2"),
                List.of("root = TextContent(\"\" + @Count(@Each([1, 2], \"i\", TextContent(\"\" + i))))", "2"),
                List.of("root = TextContent(\"\" + @Count([Card([TextContent(\"a\")]), 1]))", "2"))) {
            var result = canonical(c.get(0));
            assertEquals(c.get(1), text(result.root), c.get(0));
            assertEquals(List.of(), result.errors, c.get(0));
        }
        // A call that reads a loop variable is known only when the loop runs, and is kept.
        var loop = canonical("root = Stack(@Each([1, 2], \"i\", TextContent(\"\" + @Count([TextContent(i), 1]))))");
        assertEquals("2", text(((List<?>) Fixtures.dict(props(loop.root)).get("children")).get(0)));
        // An unknown function never lowers its arguments, so they report nothing.
        assertEquals(List.of("unknown-function"), codes(canonical("root = TextContent(\"\" + @Foo([TextContent(42)]))")));
        // Outside a computed expression the parser already checks them.
        var standalone = canonical("root = Stack([TextContent(42), TextContent(\"a\")])");
        assertEquals(1, ((List<?>) Fixtures.dict(props(standalone.root)).get("children")).size());
        assertEquals(List.of("type-mismatch"), codes(standalone));
        // An orphan is never lowered and reports nothing.
        var orphan = canonical("root = Card([TextContent(\"a\")])\nunused = @Count([TextContent(42), 1])");
        assertEquals(List.of(), orphan.errors);
        assertEquals(List.of("unused"), orphan.result.getMeta().getOrphaned());
    }

    private static List<Object> codes(Canonical result) {
        return result.errors.stream().map(e -> e.get("code")).toList();
    }

    // §2.1: a direct element of an array literal is a value position wherever the array is, so Query and
    // Mutation there report inline-reserved and are left out. Kotlin and TypeScript lang-core 1.3.0 keep a
    // null with no error when the array is in a computed expression (docs/spec-compatibility.md).
    @Test void reservedCallInAComputedArrayIsLeftOutWithInlineReserved() {
        for (var c : List.of(
                List.of("root = TextContent(@First([Query(\"q\", {}), \"ok\"]))", "ok"),
                List.of("root = TextContent(\"\" + @Count([Mutation(\"q\", {}), 1]))", "1"),
                List.of("root = TextContent(\"\" + @Count([Query(\"x\", {}, {})]))", "0"),
                List.of("root = TextContent(\"\" + @Count([@Query(\"x\", {}, {}), 1]))", "1"),
                // Arrays nested in an object value, a ternary branch and a function argument.
                List.of("root = TextContent(\"\" + @Count({a: [Query(\"q\", {}), 1]}.a))", "1"),
                List.of("root = TextContent(\"\" + @Count(true ? [Mutation(\"m\", {}), 1] : []))", "1"),
                List.of("root = TextContent(\"\" + @Count(@First([[Query(\"q\", {}), 1]])))", "1"),
                List.of("root = TextContent(\"\" + @Count(@Each([1, 2], \"i\", [Query(\"q\", {}), i])))", "2"))) {
            var result = canonical(c.get(0));
            assertEquals(c.get(1), text(result.root), c.get(0));
            assertEquals(List.of("inline-reserved"), codes(result), c.get(0));
            assertEquals("root", result.errors.get(0).get("statementId"), c.get(0));
        }
        // The error is the one the parser reports in a value position, hint included.
        var library = Catalog.forRenderer(StandardLibrary.load());
        var parsed = library.parse("root = Stack([Query(\"x\", {}, {})])").getMeta().getErrors();
        var rewritten = new Program(library);
        rewritten.set("root = Stack([TextContent(\"\" + @Count([Query(\"x\", {}, {})]))])");
        assertEquals(parsed, rewritten.result().getMeta().getErrors());
    }

    @Test void reservedCallOutsideArraysAndLiteralNullFollowTheirRules() {
        // A literal null is kept and counted (§8.4), and a reserved call in a ternary branch, an object value,
        // an operand or a function argument is in a computed expression: null with no error (§2.1).
        for (var c : List.of(
                List.of("root = TextContent(\"\" + @Count([null, 1]))", "2"),
                List.of("root = TextContent(\"\" + @Count([true ? Query(\"q\", {}) : 1, 2]))", "2"),
                List.of("root = TextContent(\"\" + ({a: Mutation(\"m\", {})}.a == null))", "true"),
                List.of("root = TextContent(\"\" + (Query(\"x\", {}, {}) == null))", "true"),
                List.of("root = TextContent(\"\" + (@First(Query(\"q\", {})) == null))", "true"))) {
            var result = canonical(c.get(0));
            assertEquals(c.get(1), text(result.root), c.get(0));
            assertEquals(List.of(), result.errors, c.get(0));
        }
        // An object value in a component argument is computed too, which Kotlin 1.3.0 reports as inline-reserved.
        var table = canonical("root = Table([Col(\"a\", {x: Query(\"x\", {}, {})})])");
        assertEquals(List.of(), table.errors);
        assertEquals(Collections.singletonMap("x", null),
                Fixtures.dict(props(((List<?>) Fixtures.dict(props(table.root)).get("columns")).get(0))).get("data"));
    }

    @Test void reservedCallInAValuePositionOrReferencedArrayReportsOnItsStatement() {
        var stack = canonical("root = Stack([Query(\"x\", {}, {}), TextContent(\"a\")])");
        assertEquals(1, ((List<?>) Fixtures.dict(props(stack.root)).get("children")).size());
        assertEquals(List.of("inline-reserved"), codes(stack));
        // A referenced array statement reports on that statement once, however often it is read.
        var referenced = canonical("root = Stack([TextContent(\"\" + @Count(items)), TextContent(\"\" + @Count(items))])\n"
                + "items = [Mutation(\"m\", {}), 2]");
        assertEquals("1", text(((List<?>) Fixtures.dict(props(referenced.root)).get("children")).get(0)));
        assertEquals(List.of(Map.of("code", "inline-reserved", "statementId", "items")), referenced.errors.stream()
                .map(e -> Map.of("code", e.get("code"), "statementId", e.get("statementId"))).toList());
        // An orphan is never lowered, so it reports nothing, as the parser does in a value position.
        var orphan = canonical("root = Card([TextContent(\"a\")])\nunused = [Query(\"x\", {}), 1]");
        assertEquals(List.of(), orphan.errors);
        assertEquals(List.of("unused"), orphan.result.getMeta().getOrphaned());
    }

    // §1.5 lets either case parse after @, and §3.4 names the built-ins in uppercase. lang-core 1.3.0
    // matches built-in names exactly, so @count is an unknown function that evaluates to null.
    @Test void builtinNamesAreCaseSensitive() {
        var result = canonical("root = TextContent(\"\" + @count([1, 2]))");
        assertEquals("", text(result.root));
        assertEquals(List.of("unknown-function"), result.errors.stream().map(e -> e.get("code")).toList());
        assertEquals("2", text(root("root = TextContent(\"\" + @Count([1, 2]))")));
    }

    // §3.4 rounds with JavaScript Math.round and leaves overflow unspecified. lang-core 1.3.0 scales by
    // 10^decimals first, as TypeScript does: 10^310 overflows to Infinity and Infinity / Infinity is NaN,
    // and 10^-400 underflows to 0 and 0 / 0 is NaN.
    @Test void roundOverflowFollowsTheReference() {
        for (var c : List.of(
                List.of("@Round(1, 309)", "NaN"),
                List.of("@Round(1, 310)", "NaN"),
                List.of("@Round(1, -400)", "NaN"),
                List.of("@Round(1e308, 2)", "Infinity"),
                List.of("@Round(123.456, 308)", "Infinity"),
                List.of("@Round(1.005, 2)", "1"),
                List.of("@Round(-2.5)", "-2"),
                List.of("@Round(1234.5678, -2)", "1200"))) {
            var result = canonical("root = TextContent(\"\" + " + c.get(0) + ")");
            assertEquals(c.get(1), text(result.root), c.get(0));
            assertEquals(List.of(), result.errors, c.get(0));
        }
    }

    @Test void nestedEachShadowsOuterElement() {
        // §3.5: the inner loop variable should shadow the outer one, giving a, b, c.
        var stack = props(root("""
                root = Stack(@Each(outer, "x", Stack(@Each(x.kids, "x", TextContent(x)))))
                outer = [{kids: ["a", "b"]}, {kids: ["c"]}]
                """));
        var texts = new ArrayList<Object>();
        for (Object row : (List<?>) Fixtures.dict(stack).get("children"))
            for (Object cell : (List<?>) Fixtures.dict(props(row)).get("children"))
                texts.add(Fixtures.dict(props(cell)).get("text"));
        assertEquals(List.of("a", "b", "c"), texts);
    }

    @Test void distinctLoopNamesRemainIndependent() {
        var stack = props(root("""
                root = Stack(@Each(outer, "x", Stack(@Each(x.kids, "kid", TextContent(kid)))))
                outer = [{kids: ["a", "b"]}, {kids: ["c"]}]
                """));
        var texts = new ArrayList<Object>();
        for (Object row : (List<?>) Fixtures.dict(stack).get("children"))
            for (Object cell : (List<?>) Fixtures.dict(props(row)).get("children"))
                texts.add(Fixtures.dict(props(cell)).get("text"));
        assertEquals(List.of("a", "b", "c"), texts);
    }

    @Test void nestedScopeRestoresOuterAndStatementBindings() {
        var stack = props(root("""
                x = [{name: "parent", kids: ["child"]}]
                root = Stack(@Each(x, "x", Stack([Stack(@Each(x.kids, "x", TextContent(x))), TextContent(x.name)])))
                """));
        var row = props(((List<?>) Fixtures.dict(stack).get("children")).get(0));
        var children = (List<?>) Fixtures.dict(row).get("children");
        var inner = (List<?>) Fixtures.dict(props(children.get(0))).get("children");
        assertEquals("child", Fixtures.dict(props(inner.get(0))).get("text"));
        assertEquals("parent", Fixtures.dict(props(children.get(1))).get("text"));
    }

    @Test void forwardReferenceReappearsAndExplicitNullStillCounts() {
        // The parser's own frames: the settled default holds the count, as the next test shows.
        var program = new Program(StandardLibrary.load(), false);
        program.push("root = TextContent(\"\" + @Count(items))\nitems = [null, b, 1]\n");
        assertEquals(List.of("b"), program.result().getMeta().getUnresolved());
        assertEquals("2", Fixtures.dict(props(new Canonical(program.result()).root)).get("text"));
        // A number shows once its statement ends.
        program.push("b = 3\n");
        assertEquals("3", Fixtures.dict(props(new Canonical(program.result()).root)).get("text"));
        program.finish();
        assertTrue(program.result().getMeta().getUnresolved().isEmpty());
    }

    @Test void aCountOverAnUndefinedNameWaitsForIt() {
        var program = new Program(StandardLibrary.load());
        program.push("root = TextContent(\"n=\" + @Count(items))\nitems = [null, b, 1]\n");
        // b is not defined yet, so the count would change: the text before it shows alone.
        assertEquals("n=", Fixtures.dict(props(new Canonical(program.result()).root)).get("text"));
        program.push("b = 3\n");
        assertEquals("n=3", Fixtures.dict(props(new Canonical(program.result()).root)).get("text"));
        program.finish();
        assertTrue(program.result().getMeta().getUnresolved().isEmpty());
    }

    @Test void aCodeBlockWithARegexKeepsItsLineBreaks() {
        // \\d is no JSON escape, so the parser keeps the string raw, line break included.
        String source = "root = CodeBlock(\"python\", \"import re\nprint(re.findall('\\d+', s))\")";
        var library = StandardLibrary.load();
        String whole = "import re\nprint(re.findall('\\d+', s))";
        for (boolean settled : new boolean[] {true, false}) {
            var program = new Program(library, settled);
            for (int i = 0; i < source.length(); i += 3) {
                program.push(source.substring(i, Math.min(source.length(), i + 3)));
                var result = program.result();
                if (result == null || new Canonical(result).root == null) continue;
                Object code = Fixtures.dict(props(new Canonical(result).root)).get("codeString");
                if (code == null) continue;
                String text = code.toString();
                assertFalse(text.contains("\\n"), text);
                // The parser alone may show a lone backslash doubled; the settled view waits for it.
                if (settled) assertTrue(whole.startsWith(text), text);
            }
            program.finish();
            assertEquals(whole, Fixtures.dict(props(new Canonical(program.result()).root)).get("codeString"));
        }
    }

    @Test void discardedArgumentsHaveNoDependenciesAndDefinedNameStillResolves() {
        var program = new Program(StandardLibrary.load());
        program.set("root = TextContent(Count(@Sum([missing, $unused]), \"n)\") + \"!\")\nCount = \"ok\"");
        assertTrue(program.result().getMeta().getUnresolved().isEmpty());
        assertTrue(program.result().getStateDeclarations().getKeys().isEmpty());
        assertEquals("ok!", Fixtures.dict(props(new Canonical(program.result()).root)).get("text"));
    }

    @Test void inlineTailSharesStableSiblingsAndFallsBackOnEscapeAndClosure() {
        var library = StandardLibrary.load();
        var program = new Program(library, false);
        program.push("root = Stack([" + "TextContent(\"x\"),".repeat(600) + "TextContent(\"");
        var first = program.result();
        program.push("hel");
        program.push("lo");
        var second = program.result();
        var ctx = new EvaluationContext();
        var before = (OpenUIArray) first.evaluateRoot(ctx).getProps().get("children");
        var after = (OpenUIArray) second.evaluateRoot(ctx).getProps().get("children");
        assertSame(before.get(0), after.get(0));
        assertNotEquals(before.get(600), after.get(600));
        for (String chunk : List.of(" world", "\\", "n", "\"), TextContent(\"last\")])")) {
            program.push(chunk);
            var fresh = library.stream().push(program.text(), false);
            assertEquals(fresh.evaluateRoot(ctx), program.result().evaluateRoot(ctx));
            assertEquals(fresh.getMeta(), program.result().getMeta());
        }
    }

    @Test void stateTailMatchesRegularExpression() {
        var regex = java.util.regex.Pattern.compile("\\$\\w+$");
        var random = new Random(11);
        String alphabet = "$ab_9 \n\r\u0085\u2028(";
        var samples = new ArrayList<>(List.of("", "$", "$a", "x = $a", "$a\n", "$a\r\n", "$a\n\n", "$a\r",
                "$a \n", "$$a", "a$b$c", "$a\u2029", "$a\n\r"));
        for (int i = 0; i < 20_000; i++) {
            var text = new StringBuilder();
            for (int j = random.nextInt(9); j > 0; j--) text.append(alphabet.charAt(random.nextInt(alphabet.length())));
            samples.add(text.toString());
        }
        for (String sample : samples) {
            var matcher = regex.matcher(sample);
            var tail = LanguageRules.stateTail(sample);
            if (matcher.find()) {
                assertNotNull(tail, sample);
                assertEquals(matcher.start(), tail.start(), sample);
                assertEquals(matcher.group(), tail.name(), sample);
            } else assertNull(tail, sample);
        }
    }

    /** Every prefix of every fixture, interleaved with unrelated programs, against a fresh full pass. */
    @Test void memoMatchesFullPassOnEveryPrefix() throws Exception {
        var cases = new ArrayList<Map.Entry<String, com.openui.lang.Library>>();
        for (var dir : Fixtures.folders().toList()) {
            if (Files.exists(dir.resolve("input.oui")) || Files.exists(dir.resolve("chunks.json")))
                cases.add(Map.entry(Fixtures.source(dir), Fixtures.LIBRARY));
        }
        var standard = Catalog.forRenderer(StandardLibrary.load());
        for (var demo : StreamingTortureTest.demoFiles()) cases.add(Map.entry(Files.readString(demo), standard));
        for (String edge : List.of(
                "root = Stack([a, b, c])\na = 1 ? 2\n : 3\nb = TextContent(\"x\")\r\nc = Each([1, 2], \"a\", a)\n",
                "```openui\nroot = Stack([t, u])\n// note\nt = TextContent(\"a\")\nt = TextContent(\"b\")\n```\nu = 1",
                "root = Stack([x, y])\n  x = Count([1, y])\ny = Steps({steps: [\"a\", null]})\ntrue = 1\nz = $v\n$v = 2",
                "root = Stack([a, TextContent(\"\" + @Count([root, a, 1]))])\na = TextContent(\"\" + @Count([a, root, b]))\nb = 2"))
            cases.add(Map.entry(edge, standard));
        assertTrue(cases.size() > 60);
        var memo = new LanguageRules.Memo();
        var context = new EvaluationContext();
        List<com.openui.lang.RawStmt> previous = List.of();
        int reused = 0;
        for (int c = 0; c < cases.size(); c++) {
            String source = cases.get(c).getKey();
            var library = cases.get(c).getValue();
            var parser = library.stream();
            for (int k = 1; k <= source.length(); k++) {
                String prefix = source.substring(0, k);
                var original = parser.push(source.substring(k - 1, k), false);
                String closed = com.openui.lang.Statements.INSTANCE.autoClose(
                        com.openui.lang.ParserPreprocess.INSTANCE.preprocess(prefix)).text;
                var rows = memo.rows(closed);
                assertRows(com.openui.lang.Statements.INSTANCE.split(com.openui.lang.Lexer.INSTANCE.tokenize(closed)),
                        rows, prefix);
                for (int r = 0; r < Math.min(rows.size(), previous.size()); r++) if (rows.get(r) == previous.get(r)) reused++;
                previous = rows;
                var expected = LanguageRules.apply(new LanguageRules.Memo(), library, prefix, original, true);
                var actual = LanguageRules.apply(memo, library, prefix, original, true);
                assertEquals(expected.getMeta(), actual.getMeta(), prefix);
                // Action ASTs compare by identity, so compare the JSON form.
                assertEquals(String.valueOf(expected.evaluateRoot(context)), String.valueOf(actual.evaluateRoot(context)), prefix);
                if (k % 53 == 0) {
                    String other = cases.get((c + 1) % cases.size()).getKey();
                    LanguageRules.apply(memo, library, other, library.parse(other), false);
                }
            }
            var expected = LanguageRules.apply(new LanguageRules.Memo(), library, source, library.parse(source), false);
            var actual = LanguageRules.apply(memo, library, source, library.parse(source), false);
            assertEquals(expected.getMeta(), actual.getMeta(), source);
            assertEquals(String.valueOf(expected.evaluateRoot(context)), String.valueOf(actual.evaluateRoot(context)), source);
        }
        assertTrue(reused > 10_000, "reused rows " + reused);
    }

    private static void assertRows(List<com.openui.lang.RawStmt> expected, List<com.openui.lang.RawStmt> actual, String where) {
        assertEquals(expected.size(), actual.size(), where);
        for (int i = 0; i < expected.size(); i++) {
            var a = expected.get(i);
            var b = actual.get(i);
            assertEquals(List.of(a.id, a.idKind, a.start, a.end), List.of(b.id, b.idKind, b.start, b.end), where);
            assertEquals(a.tokens.getSize(), b.tokens.getSize(), where);
            for (int t = 0; t < a.tokens.getSize(); t++) {
                assertEquals(a.tokens.kind(t), b.tokens.kind(t), where);
                assertEquals(a.tokens.value(t), b.tokens.value(t), where);
                assertEquals(a.tokens.start(t), b.tokens.start(t), where);
            }
        }
    }
}
