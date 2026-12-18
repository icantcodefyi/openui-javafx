package dev.openuifx;

import com.openui.lang.OpenUIObject;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** prompt.md §3.1: the definition-time rules a library builder enforces. */
class LibrarySpecRulesTest {
    private static OpenUIObject component(String json) { return OpenUIValues.object(json); }

    @Test void aRequiredPropMayNotFollowAnOptionalOne() {
        var definition = component("""
                {"properties":{"label":{"type":"string"},"tone":{"type":"string"},"value":{"type":"number"}},
                 "required":["label","value"]}""");
        var error = assertThrows(IllegalArgumentException.class,
                () -> LibrarySpec.fromJson(StandardLibrary.spec()).extend().add("Gauge", definition, "Card.children").build());
        assertTrue(error.getMessage().contains("required prop \"value\" comes after optional prop \"tone\""), error.getMessage());
        var overridden = assertThrows(IllegalArgumentException.class,
                () -> LibrarySpec.builder("Gauge").add("Gauge", component("{\"properties\":{},\"required\":[]}"))
                        .build().extend().override("Gauge", definition).build());
        assertTrue(overridden.getMessage().contains("\"Gauge\""), overridden.getMessage());
    }

    @Test void aRequiredPropWithADefaultCountsAsOptional() {
        var definition = component("""
                {"properties":{"label":{"type":"string"},"tone":{"type":"string"},"value":{"type":"number","default":0}},
                 "required":["label","value"]}""");
        var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend().add("Gauge", definition, "Card.children").build();
        assertNotNull(((OpenUIObject) spec.toSpec().get("components")).get("Gauge"));
    }

    @Test void theStandardAndChatLibrariesExtendCleanly() {
        assertNotNull(LibrarySpec.fromJson(StandardLibrary.spec()).extend().build());
        assertNotNull(LibrarySpec.fromJson(ChatLibrary.spec()).extend().build());
    }

    @Test void aGroupMustNameExistingComponents() {
        var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend();
        spec.group(OpenUIValues.object("{\"name\":\"Extra\",\"components\":[\"Card\",\"Sparkline\"]}"));
        var error = assertThrows(IllegalArgumentException.class, spec::build);
        assertTrue(error.getMessage().contains("\"Sparkline\""), error.getMessage());
    }

    @Test void aRemovedComponentLeavesItsGroupsQuietly() {
        var spec = LibrarySpec.fromJson(StandardLibrary.spec());
        var groups = spec.toSpec().get("componentGroups").toJson();
        assertTrue(groups.contains("\"TextContent\""), groups);
        var reduced = spec.extend().remove("Callout").build();
        assertFalse(reduced.toSpec().get("componentGroups").toJson().contains("\"Callout\""));
    }

    @Test void plainJavaMapsDefineALibrary() {
        var label = new LinkedHashMap<String, Object>();
        label.put("type", "object");
        label.put("description", "A label");
        label.put("properties", Map.of("text", Map.of("type", "string")));
        label.put("required", List.of("text"));
        var call = Map.of("description", "Twice", "params",
                Map.of("type", "object", "properties", Map.of("n", Map.of("type", "number"))));
        var spec = LibrarySpec.builder("Label").add("Label", label)
                .function("Twice", call).action("Ping", call)
                .group(Map.of("name", "All", "components", List.of("Label")))
                .build();
        var components = (OpenUIObject) spec.toSpec().get("components");
        assertEquals("Label(text: string)", ((OpenUIObject) components.get("Label")).get("signature").stringOrNull());
        assertNotNull(((OpenUIObject) spec.toSpec().get("functions")).get("Twice"));
        assertTrue(spec.library().parse("root = Label(\"hi\")").getHasRoot());
    }
}
