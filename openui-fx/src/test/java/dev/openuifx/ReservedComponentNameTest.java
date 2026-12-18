package dev.openuifx;

import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** §1.3: library components, functions and actions MUST NOT use a reserved name. */
class ReservedComponentNameTest {
    private static final OpenUIObject DEFINITION = (OpenUIObject) OpenUIValue.Companion.fromJson(
            "{\"properties\":{\"label\":{\"type\":\"string\"}},\"required\":[\"label\"]}");

    @ParameterizedTest
    @ValueSource(strings = {"true", "false", "null", "Query", "Mutation", "Action",
            "Count", "First", "Last", "Sum", "Avg", "Min", "Max", "Filter", "Sort", "Round", "Abs", "Floor", "Ceil", "Each",
            "Set", "Reset", "Run", "ToAssistant", "OpenUrl"})
    void extendRejectsAReservedName(String name) {
        var builder = LibrarySpec.fromJson(StandardLibrary.spec()).extend();
        var error = assertThrows(IllegalArgumentException.class, () -> builder.add(name, DEFINITION, "Card.children"));
        assertTrue(error.getMessage().contains("\"" + name + "\""), error.getMessage());
        assertTrue(error.getMessage().contains("reserved"), error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Query", "Action", "Count", "true"})
    void aNewLibraryRejectsAReservedName(String name) {
        var error = assertThrows(IllegalArgumentException.class, () -> LibrarySpec.builder(name).add(name, DEFINITION));
        assertTrue(error.getMessage().contains("\"" + name + "\""), error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Queries", "MutationLog", "Counter", "Actions", "True", "Each2"})
    void namesThatOnlyResembleAReservedWordAreAccepted(String name) {
        var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend().add(name, DEFINITION, "Card.children").build();
        assertTrue(spec.toSpec().get("components") instanceof OpenUIObject c && c.get(name) != null);
    }

    // §1.3 reserves every $name. TypeScript lang-core 1.3.0 accepts all three.
    @Test void aStateNameNamesNoComponentFunctionOrAction() {
        var call = (OpenUIObject) OpenUIValue.Companion.fromJson("{\"params\":{\"type\":\"object\",\"properties\":{}},\"description\":\"x\"}");
        var builder = LibrarySpec.fromJson(StandardLibrary.spec()).extend();
        var component = assertThrows(IllegalArgumentException.class, () -> builder.add("$Bad", DEFINITION, "Card.children"));
        var function = assertThrows(IllegalArgumentException.class, () -> builder.function("$badFn", call));
        var action = assertThrows(IllegalArgumentException.class, () -> builder.action("$badAct", call));
        assertTrue(component.getMessage().contains("\"$Bad\" uses a reserved name"), component.getMessage());
        assertTrue(function.getMessage().contains("\"$badFn\" uses a reserved name"), function.getMessage());
        assertTrue(action.getMessage().contains("\"$badAct\" uses a reserved name"), action.getMessage());
        assertThrows(IllegalArgumentException.class, () -> LibrarySpec.builder("$Root").add("$Root", DEFINITION));
        var spec = builder.function("BadFn", call).action("BadAct", call).build();
        assertNotNull(((OpenUIObject) spec.toSpec().get("functions")).get("BadFn"));
    }

    // §1.3: a component name is an identifier with an uppercase first letter, and a call is @ and an
    // identifier. TypeScript lang-core 1.3.0's createLibrary checks only collisions and accepts these.
    @ParameterizedTest
    @ValueSource(strings = {"@Count", "@Rating", "rating", "_Rating", "Rating-Card", "Rating Card", "9Lives", "", "Ratíng"})
    void aComponentNameMustBeAnUppercaseIdentifier(String name) {
        var error = assertThrows(IllegalArgumentException.class,
                () -> LibrarySpec.fromJson(StandardLibrary.spec()).extend().add(name, DEFINITION, "Card.children"));
        assertTrue(error.getMessage().contains("\"" + name + "\" is not a component name"), error.getMessage());
        assertThrows(IllegalArgumentException.class, () -> LibrarySpec.builder(name).add(name, DEFINITION));
    }

    @ParameterizedTest
    @ValueSource(strings = {"@Count", "@Double", "Do-It", "do it", "1st", ""})
    void aFunctionOrActionNameMustBeAnIdentifier(String name) {
        var call = (OpenUIObject) OpenUIValue.Companion.fromJson("{\"params\":{\"type\":\"object\",\"properties\":{}},\"description\":\"x\"}");
        var builder = LibrarySpec.fromJson(StandardLibrary.spec()).extend();
        var function = assertThrows(IllegalArgumentException.class, () -> builder.function(name, call));
        var action = assertThrows(IllegalArgumentException.class, () -> builder.action(name, call));
        assertTrue(function.getMessage().contains("\"" + name + "\" is not an identifier"), function.getMessage());
        assertTrue(action.getMessage().contains("\"" + name + "\" is not an identifier"), action.getMessage());
    }

    // prompt.md §3.1: custom function and action names start with an uppercase letter, like the
    // built-ins. §1.5 still parses @double_it, so this is a rule for libraries, not the grammar.
    @ParameterizedTest
    @ValueSource(strings = {"double_it", "_Helper2", "notify", "copyText"})
    void aFunctionOrActionNameMustStartWithAnUppercaseLetter(String name) {
        var call = (OpenUIObject) OpenUIValue.Companion.fromJson("{\"params\":{\"type\":\"object\",\"properties\":{}},\"description\":\"x\"}");
        var builder = LibrarySpec.fromJson(StandardLibrary.spec()).extend();
        var function = assertThrows(IllegalArgumentException.class, () -> builder.function(name, call));
        var action = assertThrows(IllegalArgumentException.class, () -> builder.action(name, call));
        assertTrue(function.getMessage().contains("\"" + name + "\" must start with an uppercase letter"), function.getMessage());
        assertTrue(action.getMessage().contains("\"" + name + "\" must start with an uppercase letter"), action.getMessage());
        var spec = builder.function("Double_it", call).function("H2", call).action("Notify", call).build();
        assertNotNull(((OpenUIObject) spec.toSpec().get("functions")).get("Double_it"));
        assertNotNull(((OpenUIObject) spec.toSpec().get("actions")).get("Notify"));
    }

    // §2.2: a library may have no root component. Then only a root statement is the entry.
    @Test void aLibraryWithoutARootComponentBuilds() {
        var spec = LibrarySpec.builder(null).add("Box", DEFINITION).build();
        assertNull(spec.toSpec().get("root"));
        var library = spec.library();
        assertNull(library.getRootName());
        assertTrue(library.parse("root = Box(\"a\")").getHasRoot());
        var fallback = library.parse("page = Box(\"a\")");
        assertFalse(fallback.getHasRoot());
        assertNull(fallback.evaluateRoot(new com.openui.lang.EvaluationContext()));
        assertFalse(spec.prompt().isEmpty());
    }

    @Test void theRejectedLibraryIsLeftUnchanged() {
        var builder = LibrarySpec.fromJson(StandardLibrary.spec()).extend();
        assertThrows(IllegalArgumentException.class, () -> builder.add("Query", DEFINITION, "Card.children"));
        var spec = builder.add("Rating", DEFINITION, "Card.children").build();
        var components = (OpenUIObject) spec.toSpec().get("components");
        assertNull(components.get("Query"));
        assertNotNull(components.get("Rating"));
    }
}
