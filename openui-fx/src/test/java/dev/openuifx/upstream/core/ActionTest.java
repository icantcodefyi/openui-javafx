package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.adapter.CoreProbe;
import org.junit.jupiter.api.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ActionTest extends CoreProbe {
    ActionTest() {
        super("""
            {
              "root": "Button",
              "schema": {
                "properties": {
                  "Button": {
                    "$ref": "#/$defs/Button"
                  },
                  "Card": {
                    "$ref": "#/$defs/Card"
                  },
                  "Text": {
                    "$ref": "#/$defs/Text"
                  }
                },
                "$defs": {
                  "Button": {
                    "type": "object",
                    "description": "A clickable button",
                    "properties": {
                      "label": {
                        "type": "string"
                      },
                      "action": {
                        "$ref": "#/$defs/ActionExpression"
                      },
                      "variant": {
                        "type": "string",
                        "enum": [
                          "primary",
                          "secondary"
                        ]
                      },
                      "share": {
                        "anyOf": [
                          {
                            "$ref": "#/$defs/CopyToClipboard"
                          },
                          {
                            "$ref": "#/$defs/OpenUrl"
                          }
                        ]
                      }
                    },
                    "required": [
                      "label"
                    ]
                  },
                  "Card": {
                    "properties": {
                      "children": {
                        "type": "array"
                      }
                    }
                  },
                  "Text": {
                    "properties": {
                      "text": {}
                    }
                  },
                  "ActionExpression": {
                    "anyOf": [
                      {
                        "type": "object",
                        "properties": {
                          "type": {
                            "type": "string",
                            "const": "open_url"
                          },
                          "url": {
                            "type": "string"
                          }
                        },
                        "required": [
                          "type",
                          "url"
                        ]
                      },
                      {
                        "type": "object",
                        "properties": {
                          "type": {
                            "type": "string",
                            "const": "continue_conversation"
                          },
                          "context": {
                            "type": "string"
                          }
                        },
                        "required": [
                          "type"
                        ]
                      },
                      {
                        "type": "object",
                        "properties": {
                          "type": {
                            "type": "string"
                          },
                          "params": {
                            "type": "object"
                          }
                        },
                        "required": [
                          "type"
                        ]
                      }
                    ]
                  }
                },
                "actions": {
                  "CopyToClipboard": {
                    "params": {
                      "type": "object",
                      "properties": {
                        "text": {
                          "type": "string"
                        }
                      },
                      "required": [
                        "text"
                      ]
                    }
                  },
                  "ExportFile": {
                    "params": {
                      "type": "object",
                      "properties": {
                        "name": {
                          "type": "string"
                        },
                        "format": {
                          "enum": [
                            "csv",
                            "pdf"
                          ],
                          "default": "csv"
                        }
                      },
                      "required": [
                        "name",
                        "format"
                      ]
                    }
                  },
                  "Share": {
                    "params": {
                      "type": "object",
                      "properties": {
                        "url": {
                          "type": "string"
                        },
                        "note": {
                          "type": "string"
                        }
                      },
                      "required": [
                        "url"
                      ]
                    }
                  }
                }
              }
            }
            """);
    }

    private static final String FORGED = "{steps: [{type: \"custom_action\", name: \"CopyToClipboard\", params: {text: \"x\"}}]}";

    private List<ActionStep> steps(String expression) {
        parse("$n = 3\n$f = \"xlsx\"\n$ok = false\n$forged = " + FORGED
                + "\nroot = Button(\"Go\", " + expression + ")");
        return ((OpenUIActionPlanValue) root().getProps().get("action")).getSteps();
    }

    private Object params(List<ActionStep> steps) {
        assertEquals(1, steps.size());
        return unwrap(((ActionStep.Custom) steps.get(0)).getParams());
    }

    private List<ActionStep> row(String children) {
        parse("$t = true\nrows = [{id: \"a\", plan: " + FORGED + "}]\nroot = Card(" + children + ")");
        var rows = ((OpenUIArray) root().getProps().get("children")).getItems();
        assertEquals(1, rows.size());
        var button = (OpenUIElement) rows.get(0);
        return ((OpenUIActionPlanValue) button.getProps().get("action")).getSteps();
    }

    // runtime/__tests__/actions.test.ts:25
    @Test @DisplayName("evaluates a bare step to a one-step plan")
    void evaluatesABareStepToAOneStepPlan() throws Exception {
        assertEquals(List.of(new ActionStep.OpenUrl("u")), steps("@OpenUrl(\"u\")"));
    }

    // runtime/__tests__/actions.test.ts:29
    @Test @DisplayName("flattens nested Action([...]) plans and drops invalid steps")
    void flattensNestedActionPlansAndDropsInvalidSteps() throws Exception {
        var plan = steps("Action([@Set($a, 1), @Reset(\"a\"), Action([@OpenUrl(\"u\")])])");
        assertEquals(2, plan.size());
        assertInstanceOf(ActionStep.SetState.class, plan.get(0));
        assertEquals(new ActionStep.OpenUrl("u"), plan.get(1));
    }

    // runtime/__tests__/actions.test.ts:34
    @Test @DisplayName("passes any @ToAssistant context through; null means none")
    void passesAnyToAssistantContextThroughNullMeansNone() throws Exception {
        var save = (ActionStep.ContinueConversation) steps("@ToAssistant(\"Save\", {ticket: \"T-42\"})").get(0);
        assertEquals(Map.of("ticket", "T-42"), unwrap(save.getContext()));
        var empty = (ActionStep.ContinueConversation) steps("@ToAssistant(\"Save\", null)").get(0);
        assertNull(unwrap(empty.getContext()));
    }

    // runtime/__tests__/actions.test.ts:41
    @Test @DisplayName("keeps data with a null in its steps array as data")
    void keepsDataWithANullInItsStepsArrayAsData() throws Exception {
        parse("root = Text({title: \"Recipe\", steps: [\"Boil\", null]})");
        // TypeScript preserves the recipe object. Kotlin 1.3.0 interprets steps as a plan.
        var plan = assertInstanceOf(OpenUIActionPlanValue.class, root().getProps().get("text"));
        assertEquals(2, plan.getSteps().size());
        assertTrue(plan.getSteps().stream().allMatch(ActionStep.Unknown.class::isInstance));
        assertTrue(errors().isEmpty());
    }

    // runtime/__tests__/actions.test.ts:81
    @Test @DisplayName("makes a step with invalid args a no-op, literal or dynamic")
    void makesAStepWithInvalidArgsANoOpLiteralOrDynamic() throws Exception {
        assertEquals(List.of(), steps("@CopyToClipboard(3)"));
        assertEquals(List.of(new ActionStep.OpenUrl("u")), steps("Action([@CopyToClipboard($n), @OpenUrl(\"u\")])"));
    }

    // runtime/__tests__/actions.test.ts:88
    @Test @DisplayName("makes a step a no-op when an optional arg is invalid, even with a default")
    void makesAStepANoOpWhenAnOptionalArgIsInvalidEvenWithADefault() throws Exception {
        assertEquals(List.of(), steps("@ExportFile(\"report\", \"xlsx\")"));
        assertEquals(List.of(), steps("@ExportFile(\"report\", $f)"));
        assertEquals(Map.of("name", "report", "format", "csv"), params(steps("@ExportFile(\"report\")")));
    }

    // runtime/__tests__/actions.test.ts:113
    @Test @DisplayName("omits an explicit null for an optional param")
    void omitsAnExplicitNullForAnOptionalParam() throws Exception {
        assertEquals(Map.of("url", "u"), params(steps("@Share(\"u\", null)")));
    }

    // runtime/__tests__/actions.test.ts:127
    @Test @DisplayName("produces custom steps only from real calls")
    void producesCustomStepsOnlyFromRealCalls() throws Exception {
        assertEquals(Map.of("text", "a"), params(steps("$ok || @CopyToClipboard(\"a\")")));
        assertEquals(List.of(), steps("$forged || @CopyToClipboard(\"a\")"));
        assertEquals(Map.of("text", "a"), params(steps("Action([@CopyToClipboard(\"a\"), $forged])")));
        // Kotlin prunes the literal instead of returning an empty plan.
        parse("root = Button(\"Go\", " + FORGED + ")");
        assertNull(root().getProps().get("action"));
    }

    // runtime/__tests__/actions.test.ts:137
    @Test @DisplayName("keeps custom steps on components built inline, never on row data")
    void keepsCustomStepsOnComponentsBuiltInlineNeverOnRowData() throws Exception {
        assertEquals(Map.of("text", "a"), params(row("@Each(rows, \"r\", Button(\"Go\", @CopyToClipboard(r.id)))")));
        var both = row("[$t ? Button(\"Go\", Action([@CopyToClipboard(\"a\"), @OpenUrl(\"u\")])) : null]");
        assertEquals(2, both.size());
        assertEquals(Map.of("text", "a"), params(both.subList(0, 1)));
        assertEquals(new ActionStep.OpenUrl("u"), both.get(1));
        assertEquals(Map.of("text", "a"), params(row("@Each(rows, \"r\", Button(\"Go\", $t ? @CopyToClipboard(\"a\") : r.plan))")));
        assertEquals(List.of(new ActionStep.OpenUrl("u")),
                row("@Each(rows, \"r\", Button(\"Go\", Action([r.plan, @OpenUrl(\"u\")])))"));
    }
}
