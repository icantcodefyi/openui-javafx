package dev.openuifx.adapter;

import dev.openuifx.StandardLibrary;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** What a stream may show while its tail is unfinished. {@code |} marks where the shown text ends. */
class TailScannerTest {
    private static String shown(String marked) {
        String text = marked.replace("|", "");
        var scanner = new TailScanner();
        // Feed one character at a time, as a stream would.
        var sb = new StringBuilder();
        for (char c : text.toCharArray()) {
            sb.append(c);
            scanner.append(sb);
        }
        int end = Program.end(scanner, text, StandardLibrary.load());
        return text.substring(0, end) + (end < text.length() ? "|" + text.substring(end) : "");
    }

    private static void check(String marked) {
        String expected = marked.endsWith("|") ? marked.substring(0, marked.length() - 1) : marked;
        assertEquals(expected, shown(marked));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            // A partial escape is hidden; a complete one is shown.
            "root = TextContent(\"caf|\\",
            "root = TextContent(\"caf|\\u",
            "root = TextContent(\"caf|\\u0",
            "root = TextContent(\"caf|\\u00e",
            "root = TextContent(\"caf\\u00e9",
            "root = TextContent(\"café x|\\",
            "root = TextContent(\"a\\\\",
            "root = TextContent(\"a\\n",
            "root = TextContent('it|\\",
            "root = TextContent('a\\u",
            // An expression shows nothing of itself until its argument ends.
            "root = TextContent(|$n > 3 ? \"big\"",
            "root = TextContent(|$n > 3 ? \"b",
            "root = TextContent(|\"Sum \" + 12345.678",
            "root = TextContent(|\"Sum \" + 1",
            "root = Stack([TextContent(\"a\"),| Te",
            "root = Stack([a,| b",
            "root = TextContent(|-",
            "root = TextContent(|x.y",
            // A number waits for its argument to end: it may be the first operand of 1 + 2.
            "root = TextContent(|-4",
            "root = TextContent(|12345.",
            "root = TextContent(|12345.6",
            "root = TextContent(|1e",
            "root = TextContent(|1e-5",
            "root = TextContent(|1 + 2",
            "root = TextContent(-4)",
            "root = TextContent(12345.6)",
            "root = Stack([1, 2,| 3",
            // Strings that + joins show as far as their last whole operand.
            "root = TextContent(\"Hello \" + \"world\"",
            "root = TextContent(\"Hello \" + \"wor",
            "root = TextContent(\"Hello \" |+",
            "root = TextContent(\"Hello \" |+ ",
            "root = TextContent(\"Hello \" |+ $na",
            "root = TextContent(\"Hello \" |+ name ",
            "root = TextContent(\"Hello \" + $name |+",
            "root = TextContent(\"Hello \" + name + \"!",
            "root = TextContent(\"Hello \" + null + \"!\"",
            "root = TextContent(\"Hello \" + \"caf|\\u00",
            "title = \"Hello \" + \"wor",
            "root = TextContent(|\"a\" + 1",
            "root = TextContent(|\"a\" + x.y",
            "root = TextContent(|\"a\" + \"b\" > \"c",
            "root = TextContent(|$n + \"a\"",
            "root = TextContent(|\"a\" + -\"b\"",
            // What an unsettled argument encloses waits with it.
            "root = TextContent(|\"M \" + (3",
            "root = TextContent(|\"M \" + (3-1",
            "root = TextContent(|\"Second: \" + rows[1",
            "root = TextContent(|\"Second: \" + rows[1].a",
            "root = TextContent(|\"Top: \" + @First(@Sort(xs, \"\", \"desc\"",
            "root = TextContent(|\"Net: \" + @Round(total * 0.85, 2",
            "root = TextContent(\"Net: \" + @Round(total * 0.85, 2))",
            // A function waits for its ')' with all it holds, components too.
            "root = TextContent(|@Count([1, 2",
            "root = Stack([TextContent(\"a\"),| @Count([TextContent(\"b\")",
            "root = Stack([TextContent(\"a\"), TextContent(\"\" + @Count([1, 2]))",
            // A component, an action or @Each streams inside an unsettled argument.
            "root = Stack($x ? [TextContent(\"a",
            "root = Stack([@Each(items, \"x\", TextContent(\"a",
            "root = Stack([@Each(items, \"x\", TextContent(|x.name",
            "root = Button(\"Go\", @ToAssistant(\"Sen",
            // Items need no commas (§1.5): an operand after a finished one starts the next.
            "root = Stack([\"First\" \"Hello wor",
            "root = Stack([TextContent(\"a\") TextContent(\"b",
            "root = Stack([1 |2",
            "root = TextContent(|\"a\" + \"b\" [0]",
            // A group alone settles once it closes.
            "root = (Card([TextContent(\"Hello world\")]))",
            "root = (Card([TextContent(\"Hel",
            "root = (|1 + 2",
            "root = (1 + 2)",
            // Settled values and closed calls show in full.
            "root = TextContent(true)",
            // A word may still grow: true into trueValue.
            "root = TextContent(|true",
            "root = TextContent(\"x\")",
            "root = Stack([TextContent(\"a\")",
            "root = Stack([{a: 1,| b: c",
            "root = Stack([{|a: 1",
            "root = Stack([{a: 1,| b: 2",
            "root = Stack([{a: 1, b: 2}",
            // An object entry shows once its value starts.
            "root = Stack([{a: 1,| \"quoted k",
            "root = Stack([{a: 1,| b:",
            "root = Stack([{a: 1, b: \"x",
            "root = Stack([{a: 1, b: [\"x",
            "root = Stack([{a: 1,| b: $x ? 1 : 2",
            // Comments, prose and names before '=' open no string.
            "# \"quote",
            "root = TextContent(\"x\") // \"y",
    })
    void showsUpToTheSettledText(String marked) {
        check(marked);
    }

    @Test
    void aStateReferenceAloneInABindableArgumentStreams() {
        // $ci may still become $city: the session reports it as provisional.
        check("root = Input(\"city\", \"City\", \"text\", null, $ci");
        check("root = Input(\"city\", \"City\",| $ci");
        check("root = Input(\"city\", \"City\", \"text\", null,| $ci == 1");
        // Without commas, the reference is still the fifth argument.
        check("root = Input(\"city\" \"City\" \"text\" null $ci");
        // Inside a function call it waits with the call.
        check("root = Stack([TextContent(\"a\"),| @Count([Input(\"city\", \"City\", \"text\", null, $ci");
    }

    @Test
    void proseBeforeAStatementOpensNoString() {
        check("Here is \"a quote\nroot = TextContent(\"x");
    }

    @Test
    void onlyANameAndEqualsStartAStatement() {
        // Prose with '=' and an apostrophe: the line starts no statement, so it opens no string.
        check("It's x = 'a\nroot = TextContent(\"caf|\\u00");
        check("Score: it's = 'a\nroot = TextContent(\"x\")");
        check("x == 'a\nroot = TextContent(\"x\")");
        check("x =");
        check("x =\n= 'a\nroot = TextContent(\"x\")");
        check("1x = 'a\nroot = TextContent(\"x\")");
        check("$ = 'a\nroot = TextContent(\"x\")");
        check("$s = 'a\nroot = TextContent(\"x\")");
        check("  $s='b'\nroot = TextContent(\"caf|\\u");
    }

    @Test
    void proseBeforeAFenceEndsAtTheFence() {
        // lang-core reads the fenced block; the prose line's quote does not run into it.
        check("Score = it's 100:\n```openui\nroot = Card([TextContent(\"Hello world\")])\n```\n");
        check("Score = it's 100:\n```openui\nroot = TextContent(\"caf|\\u00");
        check("Here = Stack([a,\n```\nroot = TextContent(\"x\")");
        // A double-quoted string hides a fence, as in lang-core.
        check("Score =| \"it's\n```openui\nroot = TextContent(\"x\")");
    }

    @Test
    void codeOnAnOpeningFenceLineIsRead() {
        check("```openui root = TextContent(\"caf|\\u00");
        check("```root = TextContent(\"caf|\\u00");
        check("```  openui\troot = TextContent(\"x\")");
        // A second ``` makes the line inline code in prose.
        check("```js``` x = 'a\nroot = TextContent(\"caf|\\u");
    }

    @Test
    void aScriptBlockIsSkipped() {
        check("```openui-js\nconst q = \"\\u00\n```\n```openui\nroot = TextContent(\"caf|\\u");
        check("```OpenUI-JS\nx = '\n```\nroot = TextContent(\"x\")");
        check("```openui-js\nx = \"a\\u00");
    }

    @Test
    void backticksThatMayStartAFenceAreHeld() {
        check("root = Stack([a,\n|`");
        check("root = Stack([a,\n  |``");
        check("root = Stack([a,|\n``x");
        check("root = TextContent('a\n|``");
    }

    @Test
    void aCommentSplitAcrossChunksStaysAComment() {
        // shown() feeds one character at a time, so '//' always arrives in two pieces.
        check("// note: x = \"oops\nroot = TextContent(\"caf|\\u");
        check("/ x = 'a\nroot = TextContent(\"x\")");
        check("# x = 'a\nroot = TextContent(\"x\")");
        check("root = TextContent(\"x\") // \"y\nb = TextContent(\"caf|\\u");
    }

    @Test
    void aTernaryGoesOnAcrossLines() {
        // A next line that starts with '?' continues the statement.
        check("$ok = true\nroot = $ok\n  ? TextContent(\"caf|\\u00");
        check("root = $ok\n\n  // why\n# because\n  ? TextContent(\"caf|\\u00");
        // A '?' still waiting on its ':' carries the statement over the line break.
        check("root = $ok ?\n  TextContent(\"caf|\\u00");
        check("root = $ok\n  ? TextContent(\"a\")\n  : TextContent(\"caf|\\u00");
        // Any other next line starts afresh: a ':' alone is no continuation.
        check("root = $ok\n: 'a");
        check("root = $ok\nx = 'a|\\");
        check("root =| $ok ? 1 : 2\n? 'a");
        // As in lang-core, a closed ternary ends at the line break even after a trailing ':'.
        check("root = $ok ? 1 :\nTextContent(\"caf\\u00");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "root = Stack([Input(\"a\", [1~Input",
            "root = Stack([Input(\"a\")~Stack",
            "root = Stack([Input(\"a\"), {b: [2~Stack",
            "root = TextContent((1~",
            "root = TextContent(\"a\" + @Count([Input(\"b\"~Input",
            "root = TextContent(\"(\"~TextContent",
    })
    void openCallNamesTheInnermostCall(String text, String name) {
        var scanner = new TailScanner();
        scanner.append(text);
        assertEquals(name == null ? -1 : text.indexOf(name), scanner.openCall());
    }

    /** The parser's text for {@code raw}, read whole and one character at a time, which must agree. */
    private static String parserText(String raw) {
        var scanner = new TailScanner();
        var source = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) scanner.append(source, raw.subSequence(i, i + 1));
        String whole = TailScanner.parserText(raw);
        assertEquals(whole, source.toString(), raw);
        return whole;
    }

    @Test void theParserTextEscapesRawControlCharactersInDoubleQuotedStrings() {
        assertEquals("a = T(\"x\\ny\\tz\")", parserText("a = T(\"x\ny\tz\")"));
        assertEquals("a = T(\"x\\u0001\")", parserText("a = T(\"x\u0001\")"));
        // Single-quoted strings take raw line breaks as they are.
        assertEquals("a = T('x\ny')", parserText("a = T('x\ny')"));
        // Prose opens no string, and a quote in it escapes nothing.
        assertEquals("He said \"hi\nroot = T(\"a\")", parserText("He said \"hi\nroot = T(\"a\")"));
        // Line breaks that end an open string are whitespace at its end.
        assertEquals("a = T(\"x", parserText("a = T(\"x\n\n"));
        // Unchanged text is returned as it is.
        String plain = "root = Card([TextContent(\"x\")])\n";
        assertSame(plain, TailScanner.parserText(plain));
    }

    @Test void theParserTextDropsADanglingExponent() {
        assertEquals("x = 1", parserText("x = 1e"));
        assertEquals("x = 1", parserText("x = 1E-"));
        assertEquals("x = 1 + 2", parserText("x = 1e + 2"));
        assertEquals("x = 1e5 + 2.5E-3", parserText("x = 1e5 + 2.5E-3"));
        // Not a number: a name, a member after a dot, a second exponent and a string.
        assertEquals("x = a1e + b.e + \"1e\"", parserText("x = a1e + b.e + \"1e\""));
        assertEquals("x = 1.e", parserText("x = 1.e"));
        assertEquals("x = 1e5e", parserText("x = 1e5e"));
    }

    @Test void theParserTextJoinsALineBreakAfterATernarysColon() {
        assertEquals("x = $f ? 1 :   2", parserText("x = $f ? 1 :\n  2"));
        assertEquals("x = $f ? 1 :    2", parserText("x = $f ? 1 :\n\n  2"));
        // A fence or a comment line keeps the break, and a ':' inside brackets or after an operand is not one.
        assertEquals("x = $f ? 1 :\n```", parserText("x = $f ? 1 :\n```"));
        assertEquals("x = $f ? 1 :\n// c\n2", parserText("x = $f ? 1 :\n// c\n2"));
        assertEquals("x = {a:\n1}", parserText("x = {a:\n1}"));
        assertEquals("x = $f ? 1 : 2\ny = 3", parserText("x = $f ? 1 : 2\ny = 3"));
    }
}
