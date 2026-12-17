package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.adapter.CoreProbe;
import org.junit.jupiter.api.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SchemaTest extends CoreProbe {
    SchemaTest() {
        super("""
            {
              "root": "ObjBox",
              "schema": {
                "properties": {
                  "ObjBox": {
                    "$ref": "#/$defs/ObjBox"
                  },
                  "ArrBox": {
                    "$ref": "#/$defs/ArrBox"
                  },
                  "TagBox": {
                    "$ref": "#/$defs/TagBox"
                  },
                  "EnumBox": {
                    "$ref": "#/$defs/EnumBox"
                  },
                  "AnyBox": {
                    "$ref": "#/$defs/AnyBox"
                  },
                  "ScalarBox": {
                    "$ref": "#/$defs/ScalarBox"
                  },
                  "ListBox": {
                    "$ref": "#/$defs/ListBox"
                  },
                  "CardBox": {
                    "$ref": "#/$defs/CardBox"
                  },
                  "ReqScalar": {
                    "$ref": "#/$defs/ReqScalar"
                  },
                  "DefBox": {
                    "$ref": "#/$defs/DefBox"
                  },
                  "SlotBox": {
                    "$ref": "#/$defs/SlotBox"
                  },
                  "ChartBox": {
                    "$ref": "#/$defs/ChartBox"
                  },
                  "NestDefBox": {
                    "$ref": "#/$defs/NestDefBox"
                  },
                  "Tree": {
                    "$ref": "#/$defs/Tree"
                  }
                },
                "$defs": {
                  "ObjBox": {
                    "properties": {
                      "info": {
                        "type": "object",
                        "properties": {
                          "author": {
                            "type": "string"
                          },
                          "views": {
                            "type": "number"
                          }
                        },
                        "required": [
                          "author"
                        ]
                      }
                    },
                    "required": []
                  },
                  "ArrBox": {
                    "properties": {
                      "rows": {
                        "type": "array",
                        "items": {
                          "type": "object",
                          "properties": {
                            "label": {
                              "type": "string"
                            },
                            "value": {
                              "type": "number"
                            }
                          },
                          "required": [
                            "label"
                          ]
                        }
                      }
                    },
                    "required": []
                  },
                  "TagBox": {
                    "properties": {
                      "tags": {
                        "type": "array",
                        "items": {
                          "type": "string"
                        }
                      }
                    },
                    "required": []
                  },
                  "EnumBox": {
                    "properties": {
                      "status": {
                        "enum": [
                          "active",
                          "inactive"
                        ]
                      }
                    },
                    "required": []
                  },
                  "AnyBox": {
                    "properties": {
                      "combo": {
                        "anyOf": [
                          {
                            "type": "string"
                          },
                          {
                            "type": "number"
                          }
                        ]
                      }
                    },
                    "required": []
                  },
                  "ScalarBox": {
                    "properties": {
                      "title": {
                        "type": "string"
                      },
                      "count": {
                        "type": "number"
                      },
                      "flag": {
                        "type": "boolean"
                      }
                    },
                    "required": []
                  },
                  "ListBox": {
                    "properties": {
                      "children": {
                        "type": "array"
                      }
                    },
                    "required": []
                  },
                  "CardBox": {
                    "properties": {
                      "text": {
                        "type": "string"
                      }
                    },
                    "required": []
                  },
                  "ReqScalar": {
                    "properties": {
                      "title": {
                        "type": "string"
                      }
                    },
                    "required": [
                      "title"
                    ]
                  },
                  "DefBox": {
                    "properties": {
                      "theme": {
                        "type": "string",
                        "default": "dark"
                      }
                    },
                    "required": [
                      "theme"
                    ]
                  },
                  "SlotBox": {
                    "properties": {
                      "children": {
                        "type": "array",
                        "items": {
                          "anyOf": [
                            {
                              "$ref": "#/$defs/CardBox"
                            }
                          ]
                        }
                      }
                    },
                    "required": []
                  },
                  "ChartBox": {
                    "properties": {
                      "labels": {
                        "type": "array",
                        "items": {
                          "type": "string"
                        }
                      },
                      "variant": {
                        "enum": [
                          "grouped",
                          "stacked"
                        ]
                      }
                    },
                    "required": [
                      "labels"
                    ]
                  },
                  "NestDefBox": {
                    "properties": {
                      "cfg": {
                        "type": "object",
                        "properties": {
                          "mode": {
                            "enum": [
                              "fast",
                              "slow"
                            ],
                            "default": "fast"
                          },
                          "retries": {
                            "type": "number",
                            "default": 3
                          }
                        },
                        "required": [
                          "mode"
                        ]
                      }
                    },
                    "required": []
                  },
                  "Tree": {
                    "properties": {
                      "node": {
                        "$ref": "#/$defs/__schema0"
                      }
                    },
                    "required": [
                      "node"
                    ]
                  },
                  "__schema0": {
                    "type": "object",
                    "properties": {
                      "label": {
                        "type": "string"
                      }
                    }
                  }
                }
              }
            }
            """);
    }

    // parser/__tests__/materialize.validation.test.ts:341
    @Test @DisplayName("skips malformed/uncheckable schemas and applies documented leaf edges (direct)")
    void skipsMalformedSchemasAndChecksLeaves() {
        for (var fragment : List.of("{}", "{\"$ref\":\"#/$defs/Thing\"}", "{\"oneOf\":[{\"type\":\"string\"}]}"))
            leaf(fragment, "5");
        leaf("{\"type\":\"array\",\"items\":[{\"type\":\"string\"}]}", "[5]");
        leaf("{\"type\":\"date\"}", "\"x\"");
        leaf("{\"type\":\"object\",\"required\":\"author\"}", "{}");
        leaf("{\"type\":\"object\",\"required\":[\"a\"]}", "{}", "missing-required");
        leaf("{\"type\":\"integer\"}", "1.5");
        leaf("{\"type\":\"integer\"}", "\"3\"", "type-mismatch");
        leaf("{\"const\":\"fixed\"}", "\"loose\"", "type-mismatch");
        assertTrue(error().getMessage().contains("one of [\"fixed\"]"));
        leaf("{\"enum\":[\"active\"]}", "{a: 1}");
    }

    private void leaf(String fragment, String input, String... expected) {
        library(dev.openuifx.adapter.Program.library("""
                {"root":"X","schema":{"properties":{"X":{}},"$defs":{"X":{"properties":{"p":%s}}}}}
                """.formatted(fragment)));
        parse("root = X(" + input + ")");
        assertEquals(List.of(expected), codes(), fragment);
    }

    private void check(String expression, String... expected) {
        parse("root = " + expression);
        assertEquals(List.of(expected), errors().stream()
                .map(e -> e.getCode().getWire() + ":" + e.getPath()).sorted().toList());
    }

    private void message(String expression, String fragment) {
        parse("root = " + expression);
        assertTrue(error().getMessage().contains(fragment), error().getMessage());
    }

    private Object read(String expression, String key) {
        parse("root = " + expression);
        return prop(key);
    }

    private void absent(String expression, String key) {
        parse("root = " + expression);
        assertFalse(root().getProps().getKeys().contains(key));
    }

    // parser/__tests__/library-spec-type.test.ts:47
    @Test @DisplayName("parses with its schema")
    void parsesWithItsSchema() throws Exception {
        library(dev.openuifx.adapter.Program.library("""
            {"root": "Box", "components": {"Box": {"signature": null, "description": "A box."}}, "schema": {"$schema": "https://json-schema.org/draft/2020-12/schema", "type": "object", "properties": {"Box": {"$ref": "#/$defs/Box"}}, "required": ["Box"], "additionalProperties": false, "$defs": {"Box": {"type": "object", "properties": {"width": {"$ref": "#/$defs/Length"}}, "additionalProperties": false, "description": "A box."}, "Length": {"type": ["number", "string"]}}}}
            """));
        parse("root = Box(\"50%\")");
        assertEquals("50%", prop("width"));
    }

    // parser/__tests__/library-spec-type.test.ts:119
    @Test @DisplayName("is accepted by generateSystemPrompt and createParser")
    void isAcceptedByGenerateSystemPromptAndCreateParser() throws Exception {
        library(dev.openuifx.adapter.Program.library("""
            {"root": "Box", "components": {"Box": {"signature": null}}, "schema": {"properties": {"Box": {"$ref": "#/$defs/Box"}}, "$defs": {"Box": {"type": "object", "properties": {"shape": {"$ref": "#/$defs/Shape"}, "size": {"$ref": "#/$defs/Size"}, "style": {"$ref": "#/$defs/Style"}, "child": {"$ref": "#/$defs/Node"}}, "required": ["shape", "size"], "additionalProperties": false, "id": "Box"}, "Shape": {"oneOf": [{"type": "object", "properties": {"kind": {"type": "string", "const": "circle"}}, "required": ["kind"], "additionalProperties": false}, {"type": "object", "properties": {"kind": {"type": "string", "const": "square"}}, "required": ["kind"], "additionalProperties": false}], "id": "Shape"}, "Size": {"enum": ["auto", 1, 2], "id": "Size"}, "Style": {"allOf": [{"type": "object", "properties": {"color": {"type": "string"}}}, {"type": "object", "properties": {"border": {"type": "boolean"}}}], "id": "Style"}, "Node": {"id": "Node"}}}}
            """));
        parse("root = Box({kind: \"circle\"}, \"auto\")");
        assertEquals(Map.of("kind", "circle"), prop("shape"));
        assertEquals("auto", prop("size"));
    }

    // parser/__tests__/materialize.validation.test.ts:156
    @Test @DisplayName("accepts valid values and reports violations with JSON-pointer paths + distinct codes")
    void acceptsValidValuesAndReportsViolationsWithJSONPointerPathsDistinctCodes() throws Exception {
        check("ObjBox({author: \"ann\", views: 3})");
        check("ObjBox({author: \"ann\", views: \"lots\"})", "type-mismatch:/info/views");
        assertEquals("ObjBox", error().getComponent());
        check("ArrBox([{label: \"a\", value: \"x\"}])", "type-mismatch:/rows/0/value");
        check("ObjBox({views: 3})", "missing-required:/info/author");
        check("ObjBox({author: null, views: 3})", "null-required:/info/author");
    }

    // parser/__tests__/materialize.validation.test.ts:179
    @Test @DisplayName("reports container-shape mismatches and accumulates independent errors")
    void reportsContainerShapeMismatchesAndAccumulatesIndependentErrors() throws Exception {
        message("ObjBox(\"hello\")", "expects object but got string");
        message("TagBox(42)", "expects array but got number");
        message("ScalarBox({a: $x})", "expects string but got object");
        check("ArrBox([{label: 1}, {value: \"x\"}])", "missing-required:/rows/1/label",
                "type-mismatch:/rows/0/label", "type-mismatch:/rows/1/value");
        parse("root = ScalarBox(1, 1, true, \"extra\")");
        assertEquals(List.of("excess-args", "type-mismatch"), codes().stream().sorted().toList());
    }

    // parser/__tests__/materialize.validation.test.ts:205
    @Test @DisplayName("messages are self-sufficient and attributed to the defining statement")
    void messagesAreSelfSufficientAndAttributedToTheDefiningStatement() throws Exception {
        parse("root = ReqScalar()");
        assertEquals("missing required field \"/title\" — signature: ReqScalar(title*: string)", error().getMessage());
        parse("root = ChartBox(null, \"grouped\")");
        assertEquals("required field \"/labels\" cannot be null — signature: ChartBox(labels*: array, variant: \"grouped\"|\"stacked\")", error().getMessage());
        message("Nope()", "Available components: ObjBox, ArrBox");
        parse("root = ListBox([inner])\ninner = ObjBox({author: \"ann\", views: \"lots\"})");
        assertEquals("ObjBox", error().getComponent());
        assertEquals("inner", error().getStatementId());
    }

    // parser/__tests__/materialize.validation.test.ts:223
    @Test @DisplayName("prunes invalid values on OPTIONAL edges and ARRAY ITEMS — component survives")
    void prunesInvalidValuesOnOPTIONALEdgesAndARRAYITEMSComponentSurvives() throws Exception {
        assertEquals(Map.of("author", "ann"), read("ObjBox({author: \"ann\", views: \"lots\"})", "info"));
        absent("ScalarBox(5)", "title");
        absent("ObjBox({views: 3})", "info");
        assertEquals(List.of("a", "c"), read("TagBox([\"a\", 2, \"c\"])", "tags"));
        assertEquals(List.of(Map.of("label", "a", "value", 1d)),
                read("ArrBox([{label: \"a\", value: 1}, {value: 2}])", "rows"));
    }

    // parser/__tests__/materialize.validation.test.ts:241
    @Test @DisplayName("propagates through REQUIRED edges: parent pruned at an optional edge, or component dropped")
    void propagatesThroughREQUIREDEdgesParentPrunedAtAnOptionalEdgeOrComponentDropped() throws Exception {
        absent("ObjBox({author: {first: \"a\"}, views: 3})", "info");
        parse("root = ReqScalar(5)");
        assertNull(root());
    }

    // parser/__tests__/materialize.validation.test.ts:250
    @Test @DisplayName("substitutes schema defaults at every edge; absent/null required keys fill silently")
    void substitutesSchemaDefaultsAtEveryEdgeAbsentNullRequiredKeysFillSilently() throws Exception {
        assertEquals("dark", read("DefBox(5)", "theme"));
        assertEquals(1, errors().size());
        check("DefBox()");
        check("NestDefBox({mode: \"warp\", retries: 1})", "type-mismatch:/cfg/mode");
        assertEquals(Map.of("mode", "fast", "retries", 1d), prop("cfg"));
        assertEquals(Map.of("mode", "slow", "retries", 3d),
                read("NestDefBox({mode: \"slow\", retries: \"many\"})", "cfg"));
        for (String arg : List.of("{retries: 2}", "{mode: null, retries: 2}")) {
            check("NestDefBox(" + arg + ")");
            assertEquals(Map.of("mode", "fast", "retries", 2d), prop("cfg"));
        }
    }

    // parser/__tests__/materialize.validation.test.ts:275
    @Test @DisplayName("elements in data slots follow the edge rule: drop on required, prune on optional/items")
    void elementsInDataSlotsFollowTheEdgeRuleDropOnRequiredPruneOnOptionalItems() throws Exception {
        message("ChartBox(CardBox(\"x\"), \"grouped\")", "expects array but got component \"CardBox\"");
        assertNull(root());
        absent("ChartBox([\"a\"], CardBox(\"x\"))", "variant");
        assertTrue(error().getMessage().contains("expects a literal value but got component"));
        assertEquals(List.of("a", "b"), read("TagBox([\"a\", CardBox(\"x\"), \"b\"])", "tags"));
    }

    // parser/__tests__/materialize.validation.test.ts:291
    @Test @DisplayName("component slots ($ref/anyOf) accept any component; a misplaced component's own args still validate")
    void componentSlotsRefAnyOfAcceptAnyComponentAMisplacedComponentSOwnArgsStillValidate() throws Exception {
        check("SlotBox([CardBox(\"hi\"), EnumBox(\"active\")])");
        assertEquals(2, children().size());
        parse("root = ObjBox({author: CardBox(9)})");
        assertEquals(List.of("CardBox/text", "ObjBox/info/author"),
                errors().stream().map(e -> e.getComponent() + e.getPath()).sorted().toList());
    }

    // parser/__tests__/materialize.validation.test.ts:301
    @Test @DisplayName("data in a component slot is a type-mismatch and is pruned, also through a reference")
    void dataInAComponentSlotIsATypeMismatchAndIsPrunedAlsoThroughAReference() throws Exception {
        parse("root = SlotBox([CardBox(\"hi\"), {text: \"a\"}, \"b\", 3, [CardBox(\"x\")]])");
        assertEquals(1, children().size());
        assertEquals(List.of("field \"/children/1\" expects CardBox but got plain object",
                "field \"/children/2\" expects CardBox but got string",
                "field \"/children/3\" expects CardBox but got number",
                "field \"/children/4\" expects CardBox but got array"),
                errors().stream().map(OpenUIError::getMessage).toList());
        check("SlotBox(items)\nitems = [{text: \"a\"}]", "type-mismatch:/children/0");
        assertEquals(List.of(), children());
    }

    // parser/__tests__/materialize.validation.test.ts:316
    @Test @DisplayName("a $ref to a non-component def (e.g. a recursive object) is not a component slot")
    void aRefToANonComponentDefEGARecursiveObjectIsNotAComponentSlot() throws Exception {
        check("Tree({label: \"a\"})");
        assertEquals(Map.of("label", "a"), prop("node"));
    }

    // parser/__tests__/materialize.validation.test.ts:331
    @Test @DisplayName("skips dynamic values, composites, null/omitted args, and extra keys")
    void skipsDynamicValuesCompositesNullOmittedArgsAndExtraKeys() throws Exception {
        check("TagBox([\"a\", $x])");
        check("ObjBox({author: \"a\", views: Sum([1, 2])})");
        // Kotlin 1.3.0 validates anyOf here. TypeScript skips composites.
        check("AnyBox({anything: true})", "type-mismatch:/combo");
        check("ObjBox(null)");
        check("ObjBox()");
        check("ObjBox({author: \"a\", bonus: 99})");
        check("ListBox([1, \"a\", true])");
    }

    // parser/__tests__/materialize.validation.test.ts:363
    @Test @DisplayName("defers required-key and enum checks while partial, then reports them on completion")
    void defersRequiredKeyAndEnumChecksWhilePartialThenReportsThemOnCompletion() throws Exception {
        push("root = ObjBox({views: 3 ");
        assertTrue(errors().isEmpty());
        push("})\n");
        assertEquals(List.of("missing-required"), codes());
        assertEquals("/info/author", error().getPath());
        assertEquals("root", error().getStatementId());
        finish();
        push("root = EnumBox(\"bogus\" ");
        assertTrue(errors().isEmpty());
        push(")\n");
        assertEquals("/status", error().getPath());
    }

    // parser/__tests__/materialize.validation.test.ts:376
    @Test @DisplayName("keeps scalar type checks on mid-stream (only structure and enums defer)")
    void keepsScalarTypeChecksOnMidStreamOnlyStructureAndEnumsDefer() throws Exception {
        push("root = ObjBox({author: \"a\", views: \"lots\" ");
        assertTrue(meta().getIncomplete());
        assertEquals(List.of("type-mismatch"), codes());
        assertEquals("/info/views", error().getPath());
    }
}
