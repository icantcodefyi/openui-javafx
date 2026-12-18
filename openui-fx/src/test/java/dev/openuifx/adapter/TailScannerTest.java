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
            "root = TextContent(-4",
            "root = TextContent(|x.y",
            // A number's trailing dot or bare exponent is hidden.
            "root = TextContent(12345|.",
            "root = TextContent(12345.6",
            "root = TextContent(1|e",
            "root = TextContent(1|e-",
            "root = TextContent(1e-5",
            // Settled values and closed calls show in full.
            "root = TextContent(true)",
            // A word may still grow: true into trueValue.
            "root = TextContent(|true",
            "root = TextContent(\"x\")",
            "root = Stack([TextContent(\"a\")",
            "root = Stack([{a: 1, b:| c",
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
            "root = TextContent(\"(\"~TextContent",
    })
    void openCallNamesTheInnermostCall(String text, String name) {
        var scanner = new TailScanner();
        scanner.append(text);
        assertEquals(name == null ? -1 : text.indexOf(name), scanner.openCall());
    }
}
