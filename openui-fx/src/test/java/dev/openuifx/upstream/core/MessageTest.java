package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MessageTest {
    private static final OpenUIObject DATA = Vectors.read("message");

    private void check(String key) {
        for (var row : Vectors.rows(DATA, key)) {
            var attrs = new LinkedHashMap<String, String>();
            var attributes = (OpenUIObject) row.get("attributes");
            for (String name : attributes.getKeys()) attrs.put(name, Vectors.str(attributes, name));
            var expected = new OpenUIMessage(Vectors.str(row, "content"),
                    row.get("context").isNull() ? null : row.get("context"), attrs, row.get("end").boolOrNull());
            assertEquals(expected, OpenUIMessage.parse(Vectors.str(row, "raw"), row.get("streaming").boolOrNull()));
        }
    }

    // __tests__/message.test.ts:5
    @Test @DisplayName("round trips content, context, attributes, and end")
    void roundTripsContentContextAttributesAndEnd() {
        check("round trips content, context, attributes, and end");
        var first = Vectors.rows(DATA, "round trips content, context, attributes, and end").get(0);
        String raw = Vectors.str(first, "raw");
        assertEquals(raw, OpenUIMessage.parse(raw, false).encode());
    }

    // __tests__/message.test.ts:20
    @Test @DisplayName("keeps plain text byte for byte")
    void keepsPlainTextByteForByte() {
        check("keeps plain text byte for byte");
    }

    // __tests__/message.test.ts:25
    @Test @DisplayName("uses the last content and keeps non-JSON context as text")
    void usesTheLastContentAndKeepsNonJSONContextAsText() {
        check("uses the last content and keeps non-JSON context as text");
    }

    // __tests__/message.test.ts:36
    @Test @DisplayName("holds back a marker line cut mid-stream")
    void holdsBackAMarkerLineCutMidStream() {
        check("holds back a marker line cut mid-stream");
    }

    // __tests__/message.test.ts:42
    @Test @DisplayName("reads a content line that starts mid-line after a cut-off attempt")
    void readsAContentLineThatStartsMidLineAfterACutOffAttempt() {
        check("reads a content line that starts mid-line after a cut-off attempt");
    }

    // __tests__/message.test.ts:52
    @Test @DisplayName("holds back a mid-line content line cut mid-stream")
    void holdsBackAMidLineContentLineCutMidStream() {
        check("holds back a mid-line content line cut mid-stream");
    }

    // __tests__/message.test.ts:65
    @Test @DisplayName("ignores an end line before the winning content")
    void ignoresAnEndLineBeforeTheWinningContent() {
        check("ignores an end line before the winning content");
    }
}
