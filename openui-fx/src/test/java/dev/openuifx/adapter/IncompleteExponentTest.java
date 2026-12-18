package dev.openuifx.adapter;

import dev.openuifx.StandardLibrary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * §1.3: an {@code e} after the digits is an exponent marker even with no digits after it, and
 * that token is not a usable number. Its value is implementation-defined. TypeScript
 * {@code @openuidev/lang-core} 1.3.0 and Kotlin 1.3.0 evaluate it as {@code +"1e"}, which is NaN.
 * The adapter reads it as JavaScript's {@code parseFloat} does, as the number before the marker
 * ({@link ParserText}), in streaming and batch parses alike. A sign after the marker stays an operator,
 * so {@code 1e-x} reads as {@code 1 - x}, not as the number 1 next to {@code x}.
 * These cases pin that and check that the finished stream equals the batch parse (§4). The view does
 * not show such a value either way: while an argument is an unfinished expression it shows nothing
 * new (TailScanner).
 */
class IncompleteExponentTest {
    private static Object text(com.openui.lang.ParseResult result) {
        var root = Fixtures.dict(new Canonical(result).root);
        return root == null ? null : Fixtures.dict(root.get("props")).get("text");
    }

    private static Object batch(String source) {
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        program.set(source);
        return text(program.result());
    }

    @Test
    void aSignAfterADanglingExponentStaysAnOperator() {
        signStays("x = 5\nroot = TextContent(\"v \" + (1e-x))", "v -4");
        signStays("root = TextContent(\"v \" + (1e+ 2))", "v 3");
        signStays("root = TextContent(\"v \" + (2E- 1))", "v 1");
    }

    private static void signStays(String source, String expected) {
        assertEquals(expected, batch(source));
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        for (int i = 0; i < source.length(); i++) program.push(source.substring(i, i + 1));
        program.finish();
        assertEquals(expected, text(program.result()));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "root = TextContent(\"Total \" + 1e|Total 1|+2)|Total 100",
            "root = TextContent(\"Total \" + 1E-|Total 1|3)|Total 0.001",
            "root = TextContent(\"Sum \" + @Sum([1e|Sum 1|2, 1]))|Sum 101",
    })
    void unfinishedExponentIsTheNumberBeforeIt(String prefix, String partial, String rest, String complete) {
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()), false);
        program.push(prefix);
        assertEquals(partial, text(program.result()));
        var shown = new Program(Catalog.forRenderer(StandardLibrary.load()));
        shown.push(prefix);
        assertNotEquals(partial, text(shown.result()), "the view holds an unfinished expression back");
        shown.push(rest);
        assertEquals(complete, text(shown.result()));
        assertEquals(partial, batch(prefix));
        program.push(rest);
        assertEquals(complete, text(program.result()));
        program.finish();
        assertEquals(complete, text(program.result()));
        assertEquals(batch(prefix + rest), text(program.result()));
    }
}
