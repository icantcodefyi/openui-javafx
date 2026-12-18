package dev.openuifx;

import com.openui.lang.OpenUIValue;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** prompt.md §7: what {@link OpenUIMessage#encode()} writes reads back the same, and a stream never shows a cut marker. */
class OpenUIMessageTest {
    @ParameterizedTest
    @ValueSource(strings = {"123", "true", "null", "{\"a\":1}", "[1,2]", "\"quoted\"", " 7 ", "plain text", "", "{\"a\":"})
    void aStringContextReadsBackAsTheSameString(String text) {
        var message = new OpenUIMessage("root = A()", OpenUIValue.Companion.of(text), Map.of(), true);
        var read = OpenUIMessage.parse(message.encode(), false);
        assertEquals(message, read, message.encode());
    }

    @Test void rawTextIsWrittenAsIsLikeTheReference() {
        var message = new OpenUIMessage("root = A()", OpenUIValue.Companion.of("not json"), Map.of(), false);
        assertEquals("]]>openui:content\nroot = A()\n]]>openui:context\nnot json", message.encode());
        var data = new OpenUIMessage("root = A()", OpenUIValues.fromJson("{\"a\":[1,\"x\"]}"), Map.of(), false);
        assertTrue(data.encode().endsWith("\n{\"a\":[1,\"x\"]}"), data.encode());
    }

    @Test void aStoredStringContextIsUnchanged() {
        String stored = "]]>openui:content\nroot = A()\n]]>openui:context\n\"123\"\n]]>openui:end";
        var message = OpenUIMessage.parse(stored, false);
        assertEquals(OpenUIValue.Companion.of("123"), message.context());
        assertEquals(stored, message.encode());
    }

    // §7.1 and §7.3, as lang-core reads them: a mid-line content line is held from its `]]>` on.
    // A lone `]` or `]]` shows: it usually closes an array. If a retry header follows it, the
    // retry replaces the cut-off attempt as soon as the `>` arrives.
    @Test void aCutMarkerIsHeldFromItsOpeningSequence() {
        for (String prefix : List.of("", "]]>openui:content\n")) {
            String program = prefix + "root = A(\"Broken";
            assertEquals("root = A(\"Broken]]", OpenUIMessage.parse(program + "]]", true).content());
            for (String tail : List.of("]]>", "]]>openui:", "]]>openui:cont"))
                assertEquals("root = A(\"Broken", OpenUIMessage.parse(program + tail, true).content(), tail);
            assertEquals("root = B()", OpenUIMessage.parse(program + "]]>openui:content\nroot = B()", true).content());
        }
        assertEquals("x = [[1]]", OpenUIMessage.parse("x = [[1]]", true).content());
    }

    @Test void plainJavaValuesNeedNoKotlinCalls() {
        var message = OpenUIMessage.of("root = A()", Map.of("orderId", 42), Map.of("library", "support@1.2.0"), true);
        assertEquals(OpenUIValues.fromJson("{\"orderId\":42}"), message.context());
        assertEquals(Map.of("orderId", 42.0), message.contextData());
        assertEquals(message, OpenUIMessage.parse(message.encode(), false));
        assertNull(OpenUIMessage.of("root = A()", null, Map.of(), false).contextData());
    }
}
