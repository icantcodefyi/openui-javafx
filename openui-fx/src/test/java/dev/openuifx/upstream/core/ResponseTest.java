package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ResponseTest {
    private static final OpenUIObject DATA = Vectors.read("response");

    private void check(String key) {
        for (var row : Vectors.rows(DATA, key)) {
            var actual = ResponseBundle.parse(Vectors.str(row, "raw"), row.get("streaming").boolOrNull());
            var scripts = new HashSet<String>();
            for (var name : ((OpenUIArray) row.get("scripts")).getItems()) scripts.add(name.stringOrNull());
            assertEquals(new ResponseBundle(Vectors.str(row, "program"), scripts, row.get("complete").boolOrNull(),
                    row.get("isBundle").boolOrNull(), Vectors.str(row, "error"), Vectors.str(row, "scriptRevision")), actual);
        }
    }

    // runtime/renderer/__tests__/response.test.ts:15
    @Test @DisplayName("preserves an unframed response: %j")
    void preservesAnUnframedResponseJ() {
        check("preserves an unframed response: %j");
    }

    // runtime/renderer/__tests__/response.test.ts:32
    @Test @DisplayName("separates the program from its envelope")
    void separatesTheProgramFromItsEnvelope() {
        check("separates the program from its envelope");
    }

    // runtime/renderer/__tests__/response.test.ts:44
    @Test @DisplayName("accepts a bundle without scripts")
    void acceptsABundleWithoutScripts() {
        check("accepts a bundle without scripts");
    }

    // runtime/renderer/__tests__/response.test.ts:54
    @Test @DisplayName("handles Windows line endings")
    void handlesWindowsLineEndings() {
        check("handles Windows line endings");
    }

    // runtime/renderer/__tests__/response.test.ts:65
    @Test @DisplayName("uses the latest content section without retaining old scripts")
    void usesTheLatestContentSectionWithoutRetainingOldScripts() {
        check("uses the latest content section without retaining old scripts");
    }

    // runtime/renderer/__tests__/response.test.ts:81
    @Test @DisplayName("extracts script names without including script definitions in the program")
    void extractsScriptNamesWithoutIncludingScriptDefinitionsInTheProgram() {
        check("extracts script names without including script definitions in the program");
    }

    // runtime/renderer/__tests__/response.test.ts:93
    @Test @DisplayName("accepts an explicitly empty scripts section")
    void acceptsAnExplicitlyEmptyScriptsSection() {
        check("accepts an explicitly empty scripts section");
    }

    // runtime/renderer/__tests__/response.test.ts:103
    @Test @DisplayName("accepts a legacy script bundle with end marker %j")
    void acceptsALegacyScriptBundleWithEndMarkerJ() {
        check("accepts a legacy script bundle with end marker %j");
    }

    // runtime/renderer/__tests__/response.test.ts:115
    @Test @DisplayName("rejects %s after streaming finishes")
    void rejectsSAfterStreamingFinishes() {
        check("rejects %s after streaming finishes");
    }

    // runtime/renderer/__tests__/response.test.ts:144
    @Test @DisplayName("rejects malformed script JSON: %j")
    void rejectsMalformedScriptJSONJ() {
        check("rejects malformed script JSON: %j");
    }

    // runtime/renderer/__tests__/response.test.ts:159
    @Test @DisplayName("keeps every partial chunk error-free and exposes the program progressively")
    void keepsEveryPartialChunkErrorFreeAndExposesTheProgramProgressively() {
        String raw = Vectors.str(Vectors.rows(DATA, "keeps every partial chunk error-free and exposes the program progressively").get(0), "raw");
        int start = raw.indexOf('\n') + 1;
        String program = raw.substring(start, raw.indexOf("]]>openui:scripts"));
        for (int i = 1; i <= raw.length(); i++) {
            var result = ResponseBundle.parse(raw.substring(0, i), true);
            assertNull(result.error());
            assertEquals(i >= start, result.isBundle());
            if (result.isBundle()) assertFalse(result.complete());
            int length = Math.max(0, Math.min(program.length(), i - start));
            assertEquals(program.substring(0, length).stripTrailing(), result.program().stripTrailing());
        }
        check("keeps every partial chunk error-free and exposes the program progressively");
    }

    // runtime/renderer/__tests__/response.test.ts:178
    @Test @DisplayName("holds back an unfinished header while streaming: %j")
    void holdsBackAnUnfinishedHeaderWhileStreamingJ() {
        check("holds back an unfinished header while streaming: %j");
    }

    // runtime/renderer/__tests__/response.test.ts:188
    @Test @DisplayName("reads a header without a body as an empty program")
    void readsAHeaderWithoutABodyAsAnEmptyProgram() {
        check("reads a header without a body as an empty program");
    }

    // runtime/renderer/__tests__/response.test.ts:196
    @Test @DisplayName("renders a stored message without an end line: %j")
    void rendersAStoredMessageWithoutAnEndLineJ() {
        check("renders a stored message without an end line: %j");
    }

    // runtime/renderer/__tests__/response.test.ts:211
    @Test @DisplayName("rejects a scripts line without its JSON")
    void rejectsAScriptsLineWithoutItsJSON() {
        check("rejects a scripts line without its JSON");
    }

    // runtime/renderer/__tests__/response.test.ts:223
    @Test @DisplayName("preserves literal markers and comments: %j")
    void preservesLiteralMarkersAndCommentsJ() {
        check("preserves literal markers and comments: %j");
    }

    // runtime/renderer/__tests__/response.test.ts:245
    @Test @DisplayName("does not treat marker text inside script code as the end of the payload")
    void doesNotTreatMarkerTextInsideScriptCodeAsTheEndOfThePayload() {
        check("does not treat marker text inside script code as the end of the payload");
    }

    // runtime/renderer/__tests__/response.test.ts:258
    @Test @DisplayName("reads a content line that starts mid-line after a cut-off attempt")
    void readsAContentLineThatStartsMidLineAfterACutOffAttempt() {
        check("reads a content line that starts mid-line after a cut-off attempt");
    }
}
