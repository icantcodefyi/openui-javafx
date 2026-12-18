package dev.openuifx.adapter;

import com.openui.lang.*;
import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIValues;
import dev.openuifx.StandardLibrary;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * §8.2: a value that matches no option of a scalar union is a type-mismatch. lang-core 1.3.0
 * leaves every anyOf unchecked; docs/spec-compatibility.md lists the difference.
 */
class UnionValidationTest {
    private static final Library LIBRARY = Catalog.forRenderer(LibrarySpec.fromJson(StandardLibrary.spec()).extend()
            .add("Pick", OpenUIValues.object("""
                    {"type": "object", "properties": {
                      "value": {"anyOf": [{"type": "string"}, {"type": "number"}]},
                      "tags": {"anyOf": [{"type": "string"}, {"type": "array", "items": {"type": "string"}}]},
                      "level": {"anyOf": [{"enum": ["low", "high"]}, {"type": "number"}]},
                      "data": {"anyOf": [{"type": "string"}, {"type": "object", "properties": {"a": {"type": "number"}}, "required": ["a"]}]}
                    }, "required": ["value"]}
                    """), "Card.children")
            .build().library());

    private static Program parse(String source) {
        var program = new Program(LIBRARY);
        program.set(source);
        return program;
    }

    private static List<String> errors(Program program) {
        return program.result().getMeta().getErrors().stream()
                .map(e -> e.getCode().getWire() + ":" + e.getPath() + ":" + e.getMessage()).toList();
    }

    /** The props of the single child of the root card, or null when the child was dropped. */
    private static Map<?, ?> child(Program program) {
        var card = (Map<?, ?>) Fixtures.dict(new Canonical(program.result()).root).get("props");
        var children = (List<?>) card.get("children");
        return children.isEmpty() ? null : (Map<?, ?>) ((Map<?, ?>) children.get(0)).get("props");
    }

    @Test void chipsDefaultOfTheWrongTypeIsReportedAndLeftOut() {
        var program = parse("root = Card([Chips(\"c\", \"single\", [ChipItem(\"A\", \"a\")], null, true)])");
        assertEquals(List.of("type-mismatch:/defaultValue:field \"/defaultValue\" expects string | array but got boolean"),
                errors(program));
        assertFalse(child(program).containsKey("defaultValue"));
        for (String ok : List.of("\"a\"", "[\"a\", \"b\"]")) {
            var valid = parse("root = Card([Chips(\"c\", \"multiple\", [ChipItem(\"A\", \"a\")], null, " + ok + ")])");
            assertEquals(List.of(), errors(valid), ok);
            assertNotNull(child(valid).get("defaultValue"), ok);
        }
    }

    @Test void requiredScalarUnionDropsTheComponent() {
        var program = parse("root = Card([Pick(true)])");
        assertEquals(List.of("type-mismatch:/value:field \"/value\" expects string | number but got boolean"), errors(program));
        assertNull(child(program));
        assertEquals("x", child(parse("root = Card([Pick(\"x\")])")).get("value"));
        assertEquals(2.0, child(parse("root = Card([Pick(2)])")).get("value"));
        assertEquals(List.of("type-mismatch:/value:field \"/value\" expects string | number but got array"),
                errors(parse("root = Card([Pick([1])])")));
    }

    @Test void numbersAndBooleansAreNotTurnedIntoText() {
        // openui-lang would accept 3 for string | string[] as "3".
        var program = parse("root = Card([Pick(\"x\", 3)])");
        assertEquals(List.of("type-mismatch:/tags:field \"/tags\" expects string | array but got number"), errors(program));
        assertEquals(Map.of("value", "x"), child(program));
        assertEquals(List.of("type-mismatch:/tags:field \"/tags\" expects string | array but got array"),
                errors(parse("root = Card([Pick(\"x\", [\"a\", 1])])")));
    }

    @Test void enumOptionsAreChecked() {
        assertEquals(List.of(), errors(parse("root = Card([Pick(\"x\", null, \"low\")])")));
        assertEquals(List.of(), errors(parse("root = Card([Pick(\"x\", null, 3)])")));
        assertEquals(1, errors(parse("root = Card([Pick(\"x\", null, \"medium\")])")).size());
        assertEquals(1, errors(parse("root = Card([Pick(\"x\", null, false)])")).size());
    }

    @Test void unionsWithAnObjectOptionStayUnchecked() {
        // As in lang-core, which skips composite data. openui-lang would drop the whole object.
        var program = parse("root = Card([Pick(\"x\", null, null, {b: 1})])");
        assertEquals(List.of(), errors(program));
        assertEquals(Map.of("b", 1.0), child(program).get("data"));
        assertEquals(List.of(), errors(parse("root = Card([Pick(\"x\", null, null, true)])")));
    }

    @Test void runtimeValuesAndOpenStreamsAreNotJudged() {
        assertEquals(List.of(), errors(parse("$v = true\nroot = Card([Pick($v)])")));
        var streaming = new Program(LIBRARY);
        streaming.push("root = Card([Pick(\"x\", \"ab");
        assertEquals(List.of(), streaming.result().getMeta().getErrors());
    }
}
