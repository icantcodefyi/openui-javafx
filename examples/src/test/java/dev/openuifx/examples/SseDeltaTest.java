package dev.openuifx.examples;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class SseDeltaTest {

    private static String content(String json) {
        return OpenAICompatibleSseClient.extractDeltaContent(json);
    }

    @Test
    void readsContentAndIgnoresReasoning() {
        assertEquals("hi", content("""
                {"choices":[{"index":0,"delta":{"reasoning_content":"think","content":"hi"}}]}"""));
        assertNull(content("""
                {"choices":[{"delta":{"reasoning_content":"\\"content\\": \\"no\\""}}]}"""));
        assertNull(content("""
                {"choices":[{"delta":{"reasoning_content":"hmm","content":null}}]}"""));
    }

    @Test
    void readsOnlyChoicesZeroDeltaContent() {
        assertNull(content("""
                {"choices":[{"delta":{"tool_calls":[{"function":{"content":"no"}}]}}]}"""));
        assertNull(content("""
                {"choices":[{"delta":{},"logprobs":{"content":"no"}}]}"""));
        assertNull(content("""
                {"delta":{"content":"no"},"choices":[]}"""));
    }

    @Test
    void decodesEscapedQuotesAndUnicode() {
        assertEquals("a = \"x\\y\"\n\t/", content("""
                {"choices":[{"delta":{"content":"a = \\"x\\\\y\\"\\n\\t\\/"}}]}"""));
        assertEquals("caf\u00e9 \uD83D\uDE00", content("""
                {"choices":[{"delta":{"content":"caf\\u00e9 \\ud83d\\ude00"}}]}"""));
    }

    @Test
    void skipsMalformedEvents() {
        for (String bad : new String[]{"", "{", "[1,", "nope", "{\"choices\":[{\"delta\":{\"content\":\"cut",
                "{\"a\":\"\\u12\"}", "{\"a\":1}x", "[".repeat(10_000)})
            assertNull(content(bad), bad);
    }

    @Test
    void streamStopsAtDone() throws IOException {
        var deltas = new ArrayList<String>();
        OpenAICompatibleSseClient.readEvents(new BufferedReader(new StringReader("""
                : keep-alive
                data: {"choices":[{"delta":{"role":"assistant","content":""}}]}

                data: {"choices":[{"delta":{"reasoning_content":"plan"}}]}
                data: {"choices":[{"delta":{"content":"root = "}}]}
                data:{"choices":[{"delta":{"content":"Stack([])"}}]}
                data: {"choices":[],"usage":{"total_tokens":3}}
                data: [DONE]
                data: {"choices":[{"delta":{"content":"late"}}]}
                """)), deltas::add);
        assertEquals("root = Stack([])", String.join("", deltas));
    }

    @Test
    void leadingSystemMessageReplacesTheStandardPrompt() {
        var user = new OpenAICompatibleSseClient.Message("user", "Hi");
        String standard = OpenAICompatibleSseClient.buildRequestJson("m", java.util.List.of(user), "");
        assertTrue(standard.contains("\"role\":\"system\""));
        assertTrue(standard.endsWith("{\"role\":\"user\",\"content\":\"Hi\"}]}"), standard);

        var own = new OpenAICompatibleSseClient.Message("system", "Custom");
        assertEquals("{\"model\":\"m\",\"stream\":true,\"messages\":[{\"role\":\"system\",\"content\":\"Custom\"},"
                + "{\"role\":\"user\",\"content\":\"Hi\"}]}",
                OpenAICompatibleSseClient.buildRequestJson("m", java.util.List.of(own, user), ""));
    }
}
