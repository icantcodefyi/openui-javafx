package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SpecTypeTest {

    // parser/__tests__/library-spec-type.test.ts:43
    @Test @DisplayName("is accepted by generateSystemPrompt")
    void isAcceptedByGenerateSystemPrompt() {
        assertTrue(new LibrarySpec(Vectors.read("spec")).prompt().contains("Box(width?: Length)"));
    }

    // parser/__tests__/library-spec-type.test.ts:114
    @Test @DisplayName("its $defs are LibraryJSONSchema $defs")
    void itsDefsAreLibraryJSONSchemaDefs() {
        assertEquals(5, ((OpenUIObject) new LibrarySpec(Vectors.read("keywordSpec")).schema().get("$defs")).getSize());
    }
}
