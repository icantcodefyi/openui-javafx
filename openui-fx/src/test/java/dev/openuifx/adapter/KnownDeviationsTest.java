package dev.openuifx.adapter;

import dev.openuifx.StandardLibrary;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins parser behaviour that differs from the written spec, listed under "Known deviations"
 * in openui-fx/README.md. lang-core 1.3.0 gives the same results. When a dependency upgrade
 * makes one of these fail, check the new behaviour against the spec and update the README.
 */
class KnownDeviationsTest {
    private static Object root(String source) {
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        program.set(source);
        return new Canonical(program.result()).root;
    }

    private static Object props(Object element) { return Fixtures.dict(element).get("props"); }

    @Test void callWithoutAtKeepsItsArgumentsInsteadOfDroppingTheReference() {
        // §1.5 and §2.3: Count([1, 2]) is the unresolved reference Count, so only 9 should remain.
        var table = props(root("root = Table([Col(\"p\", [Count([1, 2]), 9])])"));
        var column = props(((List<?>) Fixtures.dict(table).get("columns")).get(0));
        assertEquals(List.of(List.of(1d, 2d), 9d), Fixtures.dict(column).get("data"));
    }

    @Test void countIncludesUnresolvedReferences() {
        // §2.3: with b unresolved, @Count([a, b]) is 1.
        var stack = props(root("root = Stack([TextContent(\"\" + @Count([a, b]))])\na = 1"));
        var text = props(((List<?>) Fixtures.dict(stack).get("children")).get(0));
        assertEquals("2", Fixtures.dict(text).get("text"));
    }

    @Test void nestedEachWithTheSameNameSeesTheOuterElement() {
        // §3.5: the inner loop variable should shadow the outer one, giving a, b, c.
        var stack = props(root("""
                root = Stack(@Each(outer, "x", Stack(@Each(x.kids, "x", TextContent(x)))))
                outer = [{kids: ["a", "b"]}, {kids: ["c"]}]
                """));
        var texts = new ArrayList<Object>();
        for (Object row : (List<?>) Fixtures.dict(stack).get("children"))
            for (Object cell : (List<?>) Fixtures.dict(props(row)).get("children"))
                texts.add(Fixtures.dict(props(cell)).get("text"));
        var first = Map.of("kids", List.of("a", "b"));
        assertEquals(List.of(first, first, Map.of("kids", List.of("c"))), texts);
    }

    @Test void distinctLoopNamesAvoidTheShadowingDeviation() {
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
}
