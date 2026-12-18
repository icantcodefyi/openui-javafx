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
 * While a stream ends in the marker, the next character may still make it {@code 1e3}, so the
 * adapter reads that prefix as JavaScript's {@code parseFloat} does, as the number before the
 * marker ({@link ParserText}). Anywhere else, and in a finished text, the parser reads the marker
 * as written: {@code 1e-x} and {@code 1e+ 2} are what lang-core makes of them, and so is the
 * member {@code d.1e}. These cases pin that and check that the finished stream equals the batch
 * parse (§4). The view does not show such a value either way: while an argument is an unfinished
 * expression it shows nothing new (TailScanner).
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

    /** What lang-core alone makes of {@code source}. */
    private static Object parser(String source) {
        return text(Catalog.forRenderer(StandardLibrary.load()).parse(source));
    }

    @Test
    void aMarkerThatNoDigitFollowsReadsAsTheParserReadsIt() {
        asParser("x = 5\nroot = TextContent(\"v \" + (1e-x))", "v NaN");
        asParser("root = TextContent(\"v \" + (1e+ 2))", "v NaN");
        asParser("root = TextContent(\"Total \" + 3e + \"x\")", "Total NaNx");
        // A key and a member named 1e are not the key 1.
        asParser("d = {\"1e\": \"hello\", \"1\": \"WRONG\"}\nroot = TextContent(\"m=\" + d.1e)", parser(
                "d = {\"1e\": \"hello\", \"1\": \"WRONG\"}\nroot = TextContent(\"m=\" + d.1e)"));
        asParser("d = {1e: \"hello\", 1: \"WRONG\"}\nroot = TextContent(\"m=\" + d.1e)", "m=hello");
    }

    private static void asParser(String source, Object expected) {
        assertNotEquals("m=WRONG", expected);
        assertEquals(expected, parser(source), source);
        assertEquals(expected, batch(source), source);
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()));
        for (int i = 0; i < source.length(); i++) program.push(source.substring(i, i + 1));
        program.finish();
        assertEquals(expected, text(program.result()), source);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "root = TextContent(\"Total \" + 1e|Total 1|+2)|Total 100",
            "root = TextContent(\"Total \" + 1E-|Total 1|3)|Total 0.001",
            "root = TextContent(\"Sum \" + @Sum([1e|Sum 1|2, 1]))|Sum 101",
    })
    void anUnfinishedExponentAtTheEndOfAStreamIsTheNumberBeforeIt(String prefix, String partial, String rest, String complete) {
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()), false);
        program.push(prefix);
        assertEquals(partial, text(program.result()));
        var shown = new Program(Catalog.forRenderer(StandardLibrary.load()));
        shown.push(prefix);
        assertNotEquals(partial, text(shown.result()), "the view holds an unfinished expression back");
        shown.push(rest);
        assertEquals(complete, text(shown.result()));
        // A text that finishes on the marker reads as the parser reads it.
        assertEquals(parser(prefix), batch(prefix));
        assertTrue(String.valueOf(batch(prefix)).contains("NaN"), prefix);
        program.push(rest);
        assertEquals(complete, text(program.result()));
        program.finish();
        assertEquals(complete, text(program.result()));
        assertEquals(batch(prefix + rest), text(program.result()));
    }

    @Test
    void aStreamThatEndsOnTheMarkerFinishesAsTheBatchParse() {
        String source = "root = TextContent(\"Total \" + 1e";
        var program = new Program(Catalog.forRenderer(StandardLibrary.load()), false);
        program.push(source);
        assertEquals("Total 1", text(program.result()));
        program.finish();
        assertEquals(batch(source), text(program.result()));
        assertEquals("Total NaN", text(program.result()));
    }
}
