package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.openuifx.upstream.core.Vectors.*;

class ActionSpecTest {

    private final OpenUIObject button = json("{'properties':{'label':{'type':'string'},"
            + "'action':{'$ref':'#/$defs/ActionExpression'}},'required':['label','action']}");
    private final OpenUIObject copy = json("{'description':'Copies text to the clipboard',"
            + "'params':{'properties':{'text':{'type':'string'}},'required':['text']}}");

    // runtime/__tests__/actions.test.ts:167
    @Test @DisplayName("names a custom action in a restricted slot with its ref")
    void namesACustomActionInARestrictedSlotWithItsRef() {
        var share = json("{'properties':{'share':{'anyOf':[{'$ref':'#/$defs/CopyToClipboard'},"
                + "{'$ref':'#/$defs/OpenUrl'}]}},'required':['share']}");
        var lib = LibrarySpec.builder("Share").add("Share", share).action("CopyToClipboard", copy).build();
        assertTrue(lib.prompt().contains("Share(share: @CopyToClipboard | @OpenUrl)"));
        var props = get(lib.schema(), "$defs", "CopyToClipboard", "properties");
        assertEquals("CopyToClipboard", Vectors.str(get(props, "type"), "const"));
        assertEquals(OpenUIValue.Companion.from(List.of("text")), get(props, "params").get("required"));
    }

    // runtime/__tests__/actions.test.ts:181
    @Test @DisplayName("rejects a name taken by a built-in, step, component, or function")
    void rejectsANameTakenByABuiltInStepComponentOrFunction() {
        for (String name : List.of("Sum", "OpenUrl", "Button", "Fmt"))
            fails("Action \"" + name + "\" collides", () -> LibrarySpec.builder("Button").add("Button", button)
                    .function("Fmt", json("{'params':{}}")).action(name, json("{'params':{}}")).build());
    }

    // runtime/__tests__/actions.test.ts:191
    @Test @DisplayName("leaves the prompt byte-identical without actions")
    void leavesThePromptByteIdenticalWithoutActions() {
        String step = "\n- @CopyToClipboard(text: string) — Copies text to the clipboard";
        var plain = LibrarySpec.builder("ActionButton").add("ActionButton", button).build();
        String prompt = plain.extend().action("CopyToClipboard", copy).build().prompt();
        assertTrue(prompt.contains(step));
        assertEquals(plain.prompt(), prompt.replace(step, "").replace(", @CopyToClipboard)", ")"));
    }
}
