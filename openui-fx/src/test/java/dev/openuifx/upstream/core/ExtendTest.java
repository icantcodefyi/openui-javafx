package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.openuifx.upstream.core.Vectors.*;

class ExtendTest {

    private final OpenUIObject label = json("{'properties':{'label':{'type':'string'}},'required':['label']}");
    private final OpenUIObject stack = json("{'properties':{'children':{'type':'array','items':{'anyOf':"
            + "[{'$ref':'#/$defs/Text'},{'$ref':'#/$defs/Image'}]}}},'required':['children']}");
    private final LibrarySpec base = create(label);

    private LibrarySpec create(OpenUIObject image) {
        return LibrarySpec.builder("Stack").id("base").add("Stack", stack).add("Text", label).add("Image", image)
                .add("Frame", json("{'properties':{'image':{'$ref':'#/$defs/Image'}},'required':['image']}"))
                .group(json("{'name':'Media','components':['Image','Frame'],'notes':['Frame wraps one Image']}")).build();
    }

    // __tests__/extend.test.ts:24
    @Test @DisplayName("adds a component to the library only, and leaves the base untouched")
    void addsAComponentToTheLibraryOnlyAndLeavesTheBaseUntouched() {
        String before = base.prompt();
        var lib = base.extend().add("Card", label).build();
        assertEquals(List.of("Stack", "Text", "Image", "Frame", "Card"), get(lib.toSpec(), "components").getKeys());
        assertTrue(lib.prompt().contains("Card(label: string)"));
        assertTrue(lib.prompt().contains("children: (Text | Image)[]"));
        assertEquals(before, base.prompt());
    }

    // __tests__/extend.test.ts:33
    @Test @DisplayName("adds into a slot by \"Parent.prop\" or \"Parent\", and the parser accepts it")
    void addsIntoASlotByParentPropOrParentAndTheParserAcceptsIt() {
        for (String slot : List.of("Stack.children", "Stack")) {
            var lib = base.extend().add("Card", label, slot).build();
            assertTrue(lib.prompt().contains("children: (Text | Image | Card)[]"));
            var parsed = lib.library().parse("root = Stack([Card(\"hi\")])");
            assertEquals(List.of(), parsed.getMeta().getErrors());
            var root = parsed.evaluateRoot(new EvaluationContext(parsed.getStateDeclarations(), Map.of(), Map.of(),
                    error -> kotlin.Unit.INSTANCE, null));
            var children = (OpenUIArray) root.getProps().get("children");
            assertEquals("Card", ((OpenUIElement) children.get(0)).getTypeName());
        }
    }

    // __tests__/extend.test.ts:46
    @Test @DisplayName("overrides a component and rebinds every parent")
    void overridesAComponentAndRebindsEveryParent() {
        var image = json("{'properties':{'src':{'type':'string'}},'required':['src']}");
        var lib = base.extend().override("Image", image).build();
        var merged = create(image);
        assertEquals(merged.prompt(), lib.prompt());
        assertEquals(merged.schema(), lib.schema());
    }

    // __tests__/extend.test.ts:55
    @Test @DisplayName("removes from unions and groups")
    void removesFromUnionsAndGroups() {
        var lib = base.extend().remove("Frame", "Text").build();
        assertTrue(lib.prompt().contains("children: (Image)[]"));
        assertEquals(OpenUIValue.Companion.from(List.of(json("{'name':'Media','components':['Image'],"
                + "'notes':['Frame wraps one Image']}"))), lib.toSpec().get("componentGroups"));
    }

    // __tests__/extend.test.ts:61
    @Test @DisplayName("slots a component that nests its new parent: Card(body: Stack) into Stack")
    void slotsAComponentThatNestsItsNewParentCardBodyStackIntoStack() {
        var card = json("{'properties':{'body':{'$ref':'#/$defs/Stack'}},'required':['body']}");
        var lib = base.extend().add("Card", card, "Stack").build();
        assertEquals(List.of(), lib.library().parse("root = Stack([Card(Stack([Text(\"x\")]))])").getMeta().getErrors());
        assertEquals(List.of("Card", "Frame", "Image", "Stack", "Text"), get(lib.schema(), "$defs").getKeys().stream().sorted().toList());
        assertEquals(card, get(lib.schema(), "$defs", "Card"));
    }

    // __tests__/extend.test.ts:71
    @Test @DisplayName("rebinds a self-recursive component to itself")
    void rebindsASelfRecursiveComponentToItself() {
        var tree = json("{'properties':{'children':{'type':'array','items':{'anyOf':"
                + "[{'$ref':'#/$defs/Tree'},{'$ref':'#/$defs/Text'}]}}},'required':['children']}");
        var text = json("{'properties':{'value':{'type':'string'}},'required':['value']}");
        var lib = LibrarySpec.builder("Tree").add("Tree", tree).add("Text", label).build().extend().override("Text", text).build();
        var defs = get(lib.schema(), "$defs");
        assertEquals(List.of("Text", "Tree"), defs.getKeys().stream().sorted().toList());
        assertEquals(json("{'anyOf':[{'$ref':'#/$defs/Tree'},{'$ref':'#/$defs/Text'}]}"), get(defs, "Tree", "properties", "children", "items"));
        assertEquals(text, defs.get("Text"));
    }

    // __tests__/extend.test.ts:90
    @Test @DisplayName("replaces every member of a slot in one call")
    void replacesEveryMemberOfASlotInOneCall() {
        var lib = base.extend().remove("Text", "Image", "Frame").add("Card", label, "Stack").build();
        assertTrue(lib.prompt().contains("children: (Card)[]"));
    }

    // __tests__/extend.test.ts:100
    @Test @DisplayName("adds once when two slots name the same prop")
    void addsOnceWhenTwoSlotsNameTheSameProp() {
        var lib = base.extend().add("Card", label, "Stack.children", "Stack").build();
        assertTrue(lib.prompt().contains("children: (Text | Image | Card)[]"));
    }

    // __tests__/extend.test.ts:107
    @Test @DisplayName("fails fast on bad slots and names")
    void failsFastOnBadSlotsAndNames() {
        fails("\"Frame\" has no content slot", () -> base.extend().add("Card", label, "Frame").build());
        var list = json("{'properties':{'rows':{'type':'array','items':{'$ref':'#/$defs/Text'}},"
                + "'header':{'$ref':'#/$defs/Text'}},'required':['rows']}");
        fails("a single component type (z.array(A.ref), A.ref.optional()) is not one",
                () -> LibrarySpec.builder("List").add("List", list).add("Text", label).add("Card", label, "List").build());
        fails("Candidates: Stack.children.", () -> base.extend().add("Card", label, "Stack.kids").build());
        fails("already exists", () -> base.extend().add("Text", label));
        fails("Cannot override \"Card\"", () -> base.extend().override("Card", label));
        fails("added or overridden in the same call", () -> base.extend().add("Card", label).remove("Card").build());
        fails("only type allowed", () -> base.extend().remove("Image").build());
        fails("library root", () -> base.extend().remove("Stack").build());
    }

    // __tests__/extend.test.ts:128
    @Test @DisplayName("adds functions and actions; a derived library has no id")
    void addsFunctionsAndActionsADerivedLibraryHasNoId() {
        var percent = json("{'description':'a / b','params':{'properties':{'a':{'type':'number'},"
                + "'b':{'type':'number'}},'required':['a','b']}}");
        var copy = json("{'description':'copy','params':{'properties':{}}}");
        var lib = base.extend().function("Percent", percent).action("Copy", copy).build();
        assertTrue(lib.prompt().contains("@Percent(a: number, b: number)"));
        assertSame(copy, get(lib.schema(), "actions", "Copy"));
        assertNull(lib.toSpec().get("id"));
        fails("\"Percent\" collides", () -> lib.extend().function("Percent", percent).build());
    }

    @Test void extendsStandardLibraryForBothPromptAndParser() {
        var badge = json("{'type':'object','properties':{'text':{'type':'string'}},'required':['text']}");
        var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend().add("Badge", badge, "Card.children").build();
        String prompt = spec.prompt(Map.of("bindings", true));
        assertTrue(prompt.contains("Badge(text: string)"));
        assertTrue(prompt.contains(" | Badge)[]"));
        var result = spec.library().parse("root = Stack([Card([Badge(\"New\")])])");
        assertEquals(List.of(), result.getMeta().getErrors());
    }
}
