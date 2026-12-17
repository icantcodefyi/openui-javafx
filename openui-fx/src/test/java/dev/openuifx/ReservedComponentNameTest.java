package dev.openuifx;

import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** §1.3: library components MUST NOT use a reserved name. */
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

    @Test void theRejectedLibraryIsLeftUnchanged() {
        var builder = LibrarySpec.fromJson(StandardLibrary.spec()).extend();
        assertThrows(IllegalArgumentException.class, () -> builder.add("Query", DEFINITION, "Card.children"));
        var spec = builder.add("Rating", DEFINITION, "Card.children").build();
        var components = (OpenUIObject) spec.toSpec().get("components");
        assertNull(components.get("Query"));
        assertNotNull(components.get("Rating"));
    }
}
