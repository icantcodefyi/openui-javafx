package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.openuifx.upstream.core.Vectors.*;

class PromptTest {

    private static final String MARKER = "]]>openui:config\n";
    private final LibrarySpec library = new LibrarySpec(Vectors.read("library"));
    private final LibrarySpec card = new LibrarySpec(json("{'root':'Card','components':{'Card':"
            + "{'signature':'Card(children: Component[])','description':'Root'}}}"));

    private OpenUIObject block(LibrarySpec spec, Map<String, ?> options, String instructions) {
        String raw = LibrarySpec.cloudPrompt(spec, options, instructions);
        assertTrue(raw.startsWith(MARKER));
        return (OpenUIObject) OpenUIValue.Companion.fromJson(raw.split("\n")[1]);
    }

    // parser/__tests__/prompt.test.ts:59
    @Test @DisplayName("renders a local prompt from a library spec")
    void rendersALocalPromptFromALibrarySpec() {
        String prompt = card.prompt();
        assertTrue(prompt.contains("openui-lang"));
        assertTrue(prompt.contains("Card(children: Component[])"));
        assertFalse(prompt.startsWith(MARKER));
    }

    // parser/__tests__/prompt.test.ts:66
    @Test @DisplayName("without tools, names no Query and no library component outside the spec")
    void withoutToolsNamesNoQueryAndNoLibraryComponentOutsideTheSpec() {
        String prompt = card.prompt(Map.of("bindings", true));
        assertTrue(prompt.contains("IMPORTANT @Each rule"));
        assertFalse(prompt.contains("Query"));
        assertFalse(prompt.contains("Col("));
    }

    // parser/__tests__/prompt.test.ts:75
    @Test @DisplayName("starts with the byte-exact marker")
    void startsWithTheByteExactMarker() {
        assertTrue(LibrarySpec.cloudPrompt(null, Map.of(), null).startsWith(MARKER));
    }

    // parser/__tests__/prompt.test.ts:80
    @Test @DisplayName("no library → JSON with only libraryVersion")
    void noLibraryJSONWithOnlyLibraryVersion() {
        assertEquals(json("{'libraryVersion':'0.1.0'}"), block(null, Map.of(), null));
    }

    // parser/__tests__/prompt.test.ts:86
    @Test @DisplayName("emitted keys are a subset of Cloud config keys")
    void emittedKeysAreASubsetOfCloudConfigKeys() {
        assertTrue(Set.of("libraryVersion", "customComponents", "customActions", "openrouterProvider",
                "chatLibrary", "systemPromptOptions").containsAll(block(null, Map.of(), "Be terse.").getKeys()));
    }

    // parser/__tests__/prompt.test.ts:93
    @Test @DisplayName("appends extra prose after the block")
    void appendsExtraProseAfterTheBlock() {
        String[] lines = LibrarySpec.cloudPrompt(null, Map.of(), "Be terse.").split("\n", 3);
        assertEquals("]]>openui:config", lines[0]);
        assertNotNull(OpenUIValue.Companion.fromJson(lines[1]));
        assertEquals("Be terse.", lines[2]);
    }

    // parser/__tests__/prompt.test.ts:101
    @Test @DisplayName("no instructions → sentinel + JSON only")
    void noInstructionsSentinelJSONOnly() {
        assertEquals(2, LibrarySpec.cloudPrompt(null, Map.of(), null).split("\n", -1).length);
    }

    // parser/__tests__/prompt.test.ts:107
    @Test @DisplayName("emits the library under chatLibrary, dropping components")
    void emitsTheLibraryUnderChatLibraryDroppingComponents() {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : library.toSpec().getKeys()) fields.put(key, library.toSpec().get(key));
        fields.put("components", json("{'Card':{'signature':'Card(children: (TextContent)[], title?: string)'}}"));
        var spec = new LibrarySpec((OpenUIObject) OpenUIValue.Companion.from(fields));
        var config = block(spec, Map.of(), null);
        assertEquals(List.of("chatLibrary"), config.getKeys());
        assertNull(get(config, "chatLibrary").get("components"));
        assertEquals(library.toSpec(), config.get("chatLibrary"));
    }

    // parser/__tests__/prompt.test.ts:120
    @Test @DisplayName("systemPromptOptions rides as a sibling key")
    void systempromptoptionsRidesAsASiblingKey() {
        var config = block(library, Map.of("preamble", "You generate UI for Acme."), null);
        assertEquals(List.of("chatLibrary", "systemPromptOptions"), config.getKeys());
        assertEquals(json("{'preamble':'You generate UI for Acme.'}"), config.get("systemPromptOptions"));
    }

    // parser/__tests__/prompt.test.ts:132
    @Test @DisplayName("strips Cloud-unsupported prompt flags from the wire")
    void stripsCloudUnsupportedPromptFlagsFromTheWire() {
        var config = block(library, Map.of("preamble", "Acme.", "editMode", true, "tools", List.of("search")), null);
        assertEquals(json("{'preamble':'Acme.'}"), config.get("systemPromptOptions"));
    }

    // parser/__tests__/prompt.test.ts:147
    @Test @DisplayName("promptOptions without a library throws")
    void promptoptionsWithoutALibraryThrows() {
        fails("promptOptions requires a library", () -> block(null, Map.of("preamble", "Nope."), null));
    }

    // parser/__tests__/prompt.test.ts:156
    @Test @DisplayName("invalid library throws with every issue")
    void invalidLibraryThrowsWithEveryIssue() {
        var broken = new LibrarySpec(json("{'root':'Missing','components':{},'schema':{'$defs':{'Card':"
                + "{'properties':{'body':{'$ref':'#/$defs/Nope'}},'required':['ghost']}}}}"));
        for (String issue : List.of("Invalid library", "Root component \"Missing\"",
                "Unresolvable $ref \"#/$defs/Nope\"", "required property \"ghost\""))
            fails(issue, () -> block(broken, Map.of(), null));
    }

    private static final String CARD = "{'root':'Card','components':{'Card':{'signature':'Card()'}},"
            + "'schema':{'$defs':{'Card':{'type':'object','properties':{}}}}";

    // parser/__tests__/prompt.test.ts at #1974 (lang-core 1.3.1), ported ahead of the dependency.
    @Test @DisplayName("moves a spec's own promptOptions (openui generate --spec) to systemPromptOptions")
    void movesASpecsOwnPromptOptionsToSystemPromptOptions() {
        var spec = new LibrarySpec(json(CARD + ",'promptOptions':{'preamble':'Acme.','bindings':true}}"));
        var config = block(spec, Map.of(), null);
        assertEquals(json("{'root':'Card','schema':{'$defs':{'Card':{'type':'object','properties':{}}}}}"),
                config.get("chatLibrary"));
        assertEquals(json("{'preamble':'Acme.'}"), config.get("systemPromptOptions"));
        assertEquals("]]>openui:config\n{\"chatLibrary\":{\"root\":\"Card\",\"schema\":{\"$defs\":{\"Card\":"
                + "{\"type\":\"object\",\"properties\":{}}}}},\"systemPromptOptions\":{\"preamble\":\"Acme.\"}}",
                LibrarySpec.cloudPrompt(spec, Map.of(), null));
    }

    // parser/__tests__/prompt.test.ts at #1974
    @Test @DisplayName("the same promptOptions in both the spec and the option is fine")
    void theSamePromptOptionsInBothTheSpecAndTheOptionIsFine() {
        var spec = new LibrarySpec(json(CARD + ",'promptOptions':{'preamble':'A.','bindings':true}}"));
        var config = block(spec, Map.of("preamble", "A."), null);
        assertEquals(json("{'preamble':'A.'}"), config.get("systemPromptOptions"));
        // The keys are compared in Cloud's order, not the order they were written in.
        var both = new LibrarySpec(json(CARD + ",'promptOptions':{'additionalRules':['x'],'preamble':'A.'}}"));
        var options = new LinkedHashMap<String, Object>();
        options.put("preamble", "A.");
        options.put("additionalRules", List.of("x"));
        assertEquals(json("{'preamble':'A.','additionalRules':['x']}"),
                block(both, options, null).get("systemPromptOptions"));
    }

    // parser/__tests__/prompt.test.ts at #1974
    @Test @DisplayName("different promptOptions in the spec and the option throws")
    void differentPromptOptionsInTheSpecAndTheOptionThrows() {
        var spec = new LibrarySpec(json(CARD + ",'promptOptions':{'preamble':'A.'}}"));
        fails("Different promptOptions cannot be set", () -> block(spec, Map.of("preamble", "B."), null));
        // Only keys Cloud reads count: a flag in the options alone is not a conflict.
        assertEquals(json("{'preamble':'A.'}"), block(spec, Map.of("editMode", true), null).get("systemPromptOptions"));
    }

    // Not an upstream test: pickCloudPromptOptions keeps a value only if JavaScript counts it as true.
    @Test void emptyPromptOptionsAreLeftOut() {
        var config = block(library, Map.of("preamble", ""), null);
        assertEquals(List.of("chatLibrary"), config.getKeys());
        assertEquals(json("{'libraryVersion':'0.1.0'}"), block(null, Map.of("preamble", ""), null));
    }

    // SHA-256 over UTF-8 generatePrompt output from the pinned parser/prompt.ts.
    @Test void completePromptsMatchUpstream() throws Exception {
        var sha = java.security.MessageDigest.getInstance("SHA-256");
        var options = List.of(Map.<String, Object>of(), Map.of("bindings", true), Map.of("tools",
                List.of("search", "price"), "examples", List.of("one", "two"), "additionalRules",
                List.of("Try."), "editMode", true, "inlineMode", true));
        var expected = List.of("fc7f622c4750323c5f88475fc03d6205821a29c1e450d157ee5d69d7e82a33d3",
                "db1b9f212966c8c55641650636b382621cd5c656137aa485c353a748cd8de4a3",
                "f2208955630f2725b8b76ae832b9146248b4d67f4fac689a01eee1841e0f75ec");
        for (int i = 0; i < options.size(); i++) {
            byte[] bytes = card.prompt(options.get(i)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(expected.get(i), HexFormat.of().formatHex(sha.digest(bytes)));
        }
    }
}
