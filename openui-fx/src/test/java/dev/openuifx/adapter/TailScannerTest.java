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
