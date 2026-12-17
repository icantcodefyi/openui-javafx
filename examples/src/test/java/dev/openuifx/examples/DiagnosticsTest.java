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

    @Test
    void flagsALineThatIsNotAStatement() {
        var found = check("""
                root = Stack([a])
                invalid !!!
                # a comment
                // another one
                a = TextContent("fine",
                  "small")

                don't do this
                $n = 1
                b = $n > 0
                  ? "yes"
                  : "no"
                c = "multi
                line !!!"
                """);
        assertEquals(List.of("L02", "L08"), found.stream().filter(s -> s.contains("Not a statement"))
                .map(s -> s.substring(0, 3)).toList(), found.toString());
        var fenced = check("Here's the sheet:\n```openui\nroot = TextContent(\"x\")\noops !!!\n```\nThat's all.\n");
        assertEquals(List.of("L04  Not a statement, so it is ignored. Expected: name = expression"), fenced);
    }

    @Test
    void aDefinedNameThatDoesNotResolveIsNotCalledUndefined() {
        var cycle = check("""
                root = Stack([a])
                a = Stack([b])
                b = Stack([a])
                """);
        assertTrue(cycle.stream().noneMatch(s -> s.contains("never defined")), cycle.toString());
        assertTrue(cycle.stream().anyMatch(s -> s.startsWith("L02  `a` couldn't be resolved: reference cycle a → b → a")
                && s.endsWith("It is defined on line 2")), cycle.toString());

        var self = check("root = Stack([a])\na = Stack([a])");
        assertTrue(self.stream().anyMatch(s -> s.contains("reference cycle a → a")), self.toString());

        // A ternary branch is a reference, and an object key is not.
        var ternary = check("root = Stack([a])\na = Stack([true ? a : b])\nb = TextContent(\"x\")");
        assertTrue(ternary.stream().anyMatch(s -> s.contains("reference cycle a → a")), ternary.toString());

        var broken = check("root = Stack([a])\na = )");
        assertTrue(broken.stream().noneMatch(s -> s.contains("never defined") || s.contains("cycle")),
                broken.toString());
    }
}
