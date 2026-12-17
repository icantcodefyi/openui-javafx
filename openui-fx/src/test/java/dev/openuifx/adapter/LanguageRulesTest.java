package dev.openuifx.adapter;

import com.openui.lang.EvaluationContext;
import com.openui.lang.OpenUIArray;
import dev.openuifx.StandardLibrary;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class LanguageRulesTest {
    private static Object root(String source) {
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        program.set(source);
        return new Canonical(program.result()).root;
    }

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
        var program = new Program(StandardLibrary.load());
        program.push("root = TextContent(\"\" + @Count(items))\nitems = [null, b, 1]\n");
        assertEquals(List.of("b"), program.result().getMeta().getUnresolved());
        assertEquals("2", Fixtures.dict(props(new Canonical(program.result()).root)).get("text"));
        program.push("b = 3");
        assertEquals("3", Fixtures.dict(props(new Canonical(program.result()).root)).get("text"));
        program.finish();
        assertTrue(program.result().getMeta().getUnresolved().isEmpty());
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
        var program = new Program(library);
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
}
