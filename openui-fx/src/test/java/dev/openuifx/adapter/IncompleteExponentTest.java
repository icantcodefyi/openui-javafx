package dev.openuifx.adapter;

import dev.openuifx.StandardLibrary;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * §1.3: an {@code e} after the digits is an exponent marker even with no digits after it, and
 * that token is not a usable number. The written spec gives it no other value, and TypeScript
 * {@code @openuidev/lang-core} 1.3.0 evaluates it as {@code +"1e"}, which is NaN, in streaming and
 * batch parses alike. These cases pin that agreement, the expected values being the reference's
 * output for the same text, and check that the finished stream equals the batch parse (§4).
 * A change here after an upgrade means docs/spec-compatibility.md needs updating. The view does not
 * show such a value: while an argument is an unfinished expression it shows nothing new (TailScanner).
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

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "root = TextContent(\"Total \" + 1e|Total NaN|+2)|Total 100",
            "root = TextContent(\"Total \" + 1E-|Total NaN|3)|Total 0.001",
            "root = TextContent(\"Sum \" + @Sum([1e|Sum NaN|2, 1]))|Sum 101",
    })
    void unfinishedExponentMatchesTheReference(String prefix, String partial, String rest, String complete) {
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
