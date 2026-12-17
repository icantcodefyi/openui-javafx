package dev.openuifx.examples;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticsTest {

    private static List<String> check(String source) {
        return Diagnostics.of(source, List.of()).stream().map(Diagnostics.Item::toString).toList();
    }

    @Test
    void theExampleAndTheDemosAreClean() {
        assertEquals(List.of(), check(PasteBench.EXAMPLE));
        assertEquals(List.of(), check("```openui\n" + PasteBench.EXAMPLE + "```\n"));
        for (var demo : Playground.DEMOS) assertEquals(List.of(), check(demo.source()), demo.name());
    }

    @Test
    void findingsNameTheirLine() {
        var found = Diagnostics.of("""
                root = Stack([a, b, gone])
                a = Bogus("x")
                b = BarChart()
                extra = TextContent("gone")
                """, List.of());
        assertTrue(found.stream().anyMatch(i -> i.line() == 2 && i.message().contains("Bogus")), found.toString());
        assertFalse(found.toString().contains("Available components"), found.toString());
        assertTrue(found.stream().anyMatch(i -> i.line() == 3 && i.message().contains("/labels")), found.toString());
        assertTrue(found.stream().anyMatch(i -> i.line() == 1 && i.message().startsWith("`gone`")), found.toString());
        assertTrue(found.stream().anyMatch(i -> i.line() == 4 && i.message().startsWith("`extra`")), found.toString());
    }

    @Test
    void reportsAMissingRootAndAnUnfinishedStatement() {
        assertEquals(1, check("this is not openui").size());
        assertTrue(check("this is not openui").get(0).contains("No root"));
        assertEquals(1, check("a = TextContent(\"x\")").stream().filter(s -> s.contains("No root")).count());
        assertTrue(check("root = Stack([a])\na = TextContent(\"open").stream()
                .anyMatch(s -> s.startsWith("L02  Source ends inside")));
        assertEquals(List.of(), check("  \n"));
    }
}
