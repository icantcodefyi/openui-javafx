package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.openuifx.upstream.core.Vectors.*;

class DefinitionTest {

    private final OpenUIObject text = json("{'properties':{'text':{'type':'string'}},'required':['text'],'description':'text'}");
    private final OpenUIObject card = json("{'properties':{'title':{'type':'string'},'children':{'type':'array',"
            + "'items':{'anyOf':[{'$ref':'#/$defs/TextContent'}]}}},'required':['title','children'],'description':'card'}");

    @Test void publicIdIsOptional() {
        var builder = LibrarySpec.builder("TextContent").add("TextContent", text);
        assertNull(builder.build().toSpec().get("id"));
        assertEquals("acme-support@3", Vectors.str(builder.id("acme-support@3").build().toSpec(), "id"));
    }

    // __tests__/library.test.ts:13
    @Test @DisplayName("action slots are ActionExpression or restricted @Name refs, $refs in JSON")
    void actionSlotsAreActionExpressionOrRestrictedNameRefsRefsInJSON() {
        var button = json("{'properties':{'label':{'type':'string'},'action':{'$ref':'#/$defs/ActionExpression'},"
                + "'share':{'anyOf':[{'$ref':'#/$defs/ToAssistant'},{'$ref':'#/$defs/OpenUrl'}]}},'required':['label']}");
        var lib = LibrarySpec.builder("Button").add("Button", button).build();
        assertTrue(lib.prompt().contains("action?: ActionExpression, share?: @ToAssistant | @OpenUrl)"));
        assertTrue(lib.prompt().contains("Put several steps in Action([...])"));
        assertEquals(json("{'$ref':'#/$defs/ActionExpression'}"), get(lib.schema(), "$defs", "Button", "properties", "action"));
        assertEquals(List.of(), lib.library().parse("root = Button(\"x\", {type: \"continue_conversation\", context: \"x\"})")
                .getMeta().getErrors());
    }

    // __tests__/library.test.ts:97
    @Test @DisplayName("two libraries with same component name do not collide")
    void twoLibrariesWithSameComponentNameDoNotCollide() {
        var a = LibrarySpec.builder("Button").add("Button", json("{'properties':{'label':{'type':'string'}},"
                + "'required':['label'],'description':'Button A'}")).build();
        var b = LibrarySpec.builder("Button").add("Button", json("{'properties':{'text':{'type':'string'}},"
                + "'required':['text'],'description':'Button B'}")).build();
        assertTrue(a.prompt().contains("label: string"));
        assertTrue(b.prompt().contains("text: string"));
    }

    // __tests__/library.test.ts:120
    @Test @DisplayName("toJSONSchema produces $defs with $ref pointers")
    void tojsonschemaProducesDefsWithRefPointers() {
        var lib = LibrarySpec.builder("Card").add("TextContent", text).add("Card", card).build();
        var defs = get(lib.schema(), "$defs");
        assertNotNull(get(defs, "TextContent", "properties", "text"));
        assertNotNull(get(defs, "Card", "properties", "title"));
        assertTrue(get(defs, "Card", "properties", "children", "items").toJson().contains("#/$defs/TextContent"));
    }

    // __tests__/library.test.ts:152
    @Test @DisplayName("toSpec carries the library JSON schema alongside signatures")
    void tospecCarriesTheLibraryJSONSchemaAlongsideSignatures() {
        var group = json("{'name':'Content','components':['TextContent']}");
        var lib = LibrarySpec.builder("Card").add("TextContent", text)
                .add("Card", json("{'properties':{'title':{'type':'string'}},'required':['title']}")).group(group).build();
        var spec = lib.toSpec();
        assertEquals("Card", Vectors.str(spec, "root"));
        assertTrue(Vectors.str(get(spec, "components", "Card"), "signature").contains("title"));
        assertEquals(OpenUIValue.Companion.from(List.of(group)), spec.get("componentGroups"));
        assertEquals(lib.schema(), spec.get("schema"));
    }

    // __tests__/library.test.ts:206
    @Test @DisplayName("toJSONSchema carries defineComponent descriptions on $defs entries")
    void tojsonschemaCarriesDefineComponentDescriptionsOnDefsEntries() {
        var lib = LibrarySpec.builder("TextContent").add("TextContent", json("{'properties':{'text':{'type':'string'}},"
                + "'required':['text'],'description':'Plain text content'}")).build();
        assertEquals("Plain text content", Vectors.str(get(lib.schema(), "$defs", "TextContent"), "description"));
    }

    // __tests__/library.test.ts:224
    @Test @DisplayName("component .ref resolves name even when not in this library")
    void componentRefResolvesNameEvenWhenNotInThisLibrary() {
        var lib = LibrarySpec.builder("Card").add("Card", card).build();
        assertTrue(lib.prompt().contains("TextContent"));
        assertFalse(lib.prompt().contains("children: any"));
    }
}
