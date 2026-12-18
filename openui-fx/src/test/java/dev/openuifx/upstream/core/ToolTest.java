package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.adapter.CoreProbe;
import org.junit.jupiter.api.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ToolTest extends CoreProbe {

    private int calls;
    private final List<OpenUIError> evaluationErrors = new ArrayList<>();
    private static final List<String> KINDS = List.of("Query", "Mutation");

    ToolTest() {
        super(SPEC);
        library(Library.Companion.fromJson(SPEC, Map.of(
                "Format", args -> {
                    calls++;
                    return value(args.get("value").toJsString() + ":" + args.get("label").toJsString());
                },
                "Percent", args -> value(String.format(Locale.ROOT, "%.1f%%",
                        (double) unwrap(args.get("part")) * 100 / (double) unwrap(args.get("total")))),
                "Sum2", args -> value(value(((List<?>) unwrap(args.get("numbers"))).stream()
                        .mapToDouble(v -> (double) v).sum()).toJsString()))));
    }

    private EvaluationContext context(int n) {
        return new EvaluationContext((OpenUIObject) value(Map.of("$n", n)),
                Map.of("q", value(Map.of("value", 7))),
                Map.of("m", new MutationResult(MutationResult.Status.Success,
                        value(Map.of("value", 7)), value(null))),
                e -> { evaluationErrors.add(e); return kotlin.Unit.INSTANCE; }, null);
    }

    private OpenUIObject job(String kind, String source, int n) {
        parse("root = Text(\"Healthy\")\njob = " + kind + source);
        var ctx = context(n);
        assertEquals(0, calls);
        if (kind.equals("Query")) {
            var node = result.toQueryNode(result.getQueryStatements().get(0), ctx);
            assertEquals("save", node.getToolName());
            return (OpenUIObject) node.getArgs();
        }
        var node = result.toMutationNode(result.getMutationStatements().get(0), ctx);
        assertEquals("save", node.getToolName());
        return (OpenUIObject) node.getArgs();
    }

    private void expression(String source, Object expected, String... diagnostics) {
        for (var kind : KINDS) {
            calls = 0;
            var args = job(kind, "(\"save\", {value: " + source + "})", 2);
            assertEquals(List.of(diagnostics), codes(), source);
            assertTrue(errors().stream().allMatch(e -> "job".equals(e.getStatementId())));
            assertEquals(Collections.singletonMap("value", expected), unwrap(args), source);
            if (expected == null || source.startsWith("false")) assertEquals(0, calls);
        }
    }

    private static final String SPEC = """
        {
          "root": "Text",
          "schema": {
            "properties": {
              "Text": {
                "$ref": "#/$defs/Text"
              }
            },
            "$defs": {
              "Text": {
                "properties": {
                  "value": {}
                },
                "required": []
              }
            },
            "functions": {
              "Format": {
                "params": {
                  "type": "object",
                  "properties": {
                    "value": {
                      "type": "number"
                    },
                    "label": {
                      "type": "string",
                      "default": "default"
                    }
                  },
                  "required": [
                    "value",
                    "label"
                  ]
                },
                "returns": {
                  "type": "string"
                }
              },
              "Percent": {
                "params": {
                  "type": "object",
                  "properties": {
                    "part": {
                      "type": "number"
                    },
                    "total": {
                      "type": "number",
                      "default": 100
                    }
                  },
                  "required": [
                    "part",
                    "total"
                  ]
                },
                "returns": {
                  "type": "string"
                }
              },
              "Sum2": {
                "params": {
                  "type": "object",
                  "properties": {
                    "numbers": {
                      "type": "array",
                      "items": {
                        "type": "number"
                      }
                    },
                    "label": {
                      "type": "string"
                    }
                  },
                  "required": [
                    "numbers"
                  ]
                },
                "returns": {
                  "type": "string"
                }
              }
            }
          }
        }
        """;

    // parser/__tests__/toolCompatibility.test.ts:15
    @Test @DisplayName("preserves %s")
    void preservesS() throws Exception {
        expression("@Format(25)", "25:default");
        expression("@Format(25, null)", "25:default");
        expression("@Format(25, \"label\")", "25:label");
        expression("@Format(25, 10)", "25:default", "type-mismatch");
        expression("@Format(\"bad\")", null, "type-mismatch");
        expression("@Format()", null, "missing-required");
        expression("@Format(null)", null, "null-required");
        expression("@Format(25, \"label\", 3)", "25:label", "excess-args");
        expression("@Format($n)", "2:default");
        expression("@Each([1, 2], x, @Format(x))", List.of("1:default", "2:default"));
        expression("@Each([1, 2], x, @Each([3, 4], y, x + y))", List.of(List.of(4d, 5d), List.of(5d, 6d)));
        expression("false ? @Format(99) : 42", 42d);
    }

    // parser/__tests__/toolCompatibility.test.ts:65
    @Test @DisplayName("keeps Set, Reset and Run as action data without performing state writes or tools")
    void keepsSetResetAndRunAsActionDataWithoutPerformingStateWritesOrTools() throws Exception {
        for (var kind : KINDS) {
            var args = job(kind, "(\"save\", {plan: Action([@Set($n, $n + 1), @Reset($n), @Run(q)])})\nq = Query(\"load\")", 2);
            var steps = ((OpenUIActionPlanValue) args.get("plan")).getSteps();
            assertEquals(3, steps.size());
            assertEquals("$n", assertInstanceOf(ActionStep.SetState.class, steps.get(0)).getTarget());
            assertInstanceOf(ActionStep.Reset.class, steps.get(1));
            assertEquals("q", assertInstanceOf(ActionStep.Run.class, steps.get(2)).getStatementId());
        }
    }

    // parser/__tests__/toolReferences.test.ts:17
    @Test @DisplayName("resolves forward and chained references in tool names and nested arguments")
    void resolvesForwardAndChainedReferencesInToolNamesAndNestedArguments() throws Exception {
        for (var kind : KINDS) {
            var args = unwrap(job(kind, "(tool, args)\ntool = \"save\"\nargs = {amount: amount, nested: [alias]}\namount = 42\nalias = amount", 3));
            assertTrue(errors().isEmpty());
            assertTrue(meta().getOrphaned().isEmpty());
            assertEquals(Map.of("amount", 42d, "nested", List.of(42d)), args);
        }
    }

    // parser/__tests__/toolReferences.test.ts:26
    @Test @DisplayName("resolves function calls and preserves Each iterator scope")
    void resolvesFunctionCallsAndPreservesEachIteratorScope() throws Exception {
        for (var kind : KINDS) {
            var args = unwrap(job(kind, "(tool, args)\ntool = \"save\"\nargs = {total: total, rows: @Each(items, item, item + extra)}\ntotal = @Sum(items)\nitems = [1,2]\nitem = 100\nextra = 10", 3));
            assertTrue(errors().isEmpty());
            assertEquals(Map.of("total", 3d, "rows", List.of(11d, 12d)), args);
        }
    }

    // parser/__tests__/toolReferences.test.ts:33
    @Test @DisplayName("reports unknown functions in a referenced value under its owning statement")
    void reportsUnknownFunctionsInAReferencedValueUnderItsOwningStatement() throws Exception {
        for (var kind : KINDS) {
            var args = unwrap(job(kind, "(tool, args)\ntool = \"save\"\nargs = {amount: amount}\namount = @Missing(42)", 3));
            assertEquals(List.of("unknown-function"), codes());
            assertEquals("amount", error().getStatementId());
            assertEquals(Collections.singletonMap("amount", null), args);
        }
    }

    // parser/__tests__/toolReferences.test.ts:40
    @Test @DisplayName("terminates cycles and unresolved references with null values")
    void terminatesCyclesAndUnresolvedReferencesWithNullValues() throws Exception {
        for (var kind : KINDS) {
            var args = unwrap(job(kind, "(tool, args)\ntool = \"save\"\nargs = {cycle:a, missing: absent}\na = b\nb = a", 3));
            assertTrue(meta().getUnresolved().containsAll(List.of("a", "absent")));
            var expected = new HashMap<String, Object>();
            expected.put("cycle", null);
            expected.put("missing", null);
            assertEquals(expected, args);
        }
    }

    // parser/__tests__/toolReferences.test.ts:45
    @Test @DisplayName("preserves references to Query and Mutation results for runtime lookup")
    void preservesReferencesToQueryAndMutationResultsForRuntimeLookup() throws Exception {
        for (var kind : KINDS) {
            // MutationResult exposes the payload under data, unlike the TS mock resolver.
            var args = unwrap(job(kind, "(tool, args)\ntool = \"save\"\nargs = {q: q.value, m: m.data.value}\nq = Query(\"load\")\nm = Mutation(\"save\")", 3));
            assertEquals(Map.of("q", 7d, "m", 7d), args);
        }
    }

    // parser/__tests__/toolReferences.test.ts:52
    @Test @DisplayName("collects state dependencies through value aliases and resolves defaults and refresh")
    void collectsStateDependenciesThroughValueAliasesAndResolvesDefaultsAndRefresh() throws Exception {
        parse("root = Text(\"Healthy\")\n$n=2\nq = Query(\"save\", args, defaults, refresh)\n"
                + "args={value:alias}\nalias=$n*2\ndefaults={saved:false}\nrefresh=5000");
        var q = result.getQueryStatements().get(0);
        assertEquals(List.of("$n"), q.getDeps());
        var node = result.toQueryNode(q, context(3));
        assertEquals(Map.of("value", 6d), unwrap(node.getArgs()));
        assertEquals(Map.of("saved", false), unwrap(node.getDefaults()));
        assertEquals(5000d, node.getRefreshInterval());
    }

    // runtime/__tests__/functions.test.ts:69
    @Test @DisplayName("map args by name, validate literals at parse time, apply defaults")
    void mapArgsByNameValidateLiteralsAtParseTimeApplyDefaults() throws Exception {
        parse("root = Text(@Percent(1, 4))");
        assertEquals("25.0%", prop("value"));
        assertTrue(errors().isEmpty());
        parse("root = Text(@Percent(25))");
        assertEquals("25.0%", prop("value"));
        parse("root = Text(@Percent(\"1\", 4))");
        assertNull(prop("value"));
        assertEquals(List.of("type-mismatch"), codes());
        parse("root = Text(@Sum2([1, 2], 3, 4))");
        assertEquals("3", prop("value"));
        assertEquals(List.of("excess-args", "type-mismatch"), codes());
        parse("root = Text(@Sum2([1], null))");
        assertEquals("1", prop("value"));
    }

    // runtime/__tests__/functions.test.ts:80
    @Test @DisplayName("validate literal args in Query and Mutation statements at parse time")
    void validateLiteralArgsInQueryAndMutationStatementsAtParseTime() throws Exception {
        parse("root = Text(\"a\")\nq = Query(\"save\", {p: @Sum2([@Percent(\"bad\")]), n: @Percent(3)})"
                + "\nm = Mutation(\"save\", {p: @Percent(\"bad\")})");
        assertEquals(List.of("type-mismatch", "type-mismatch"), codes());
        assertEquals(List.of("q", "m"), errors().stream().map(OpenUIError::getStatementId).toList());
    }

    // runtime/__tests__/functions.test.ts:90
    @Test @DisplayName("validate dynamic args at runtime without touching the data")
    void validateDynamicArgsAtRuntimeWithoutTouchingTheData() throws Exception {
        parse("$n = [1, \"x\", 2]\nroot = Text(@Sum2($n))");
        assertEquals("3", prop("value"));
        assertTrue(errors().isEmpty());
        assertEquals(List.of(1d, "x", 2d), unwrap(result.getStateDeclarations().get("$n")));
        parse("$p = \"1\"\nroot = Text(@Percent($p))");
        result.evaluateRoot(new EvaluationContext(result.getStateDeclarations(), Map.of(), Map.of(),
                e -> { evaluationErrors.add(e); return kotlin.Unit.INSTANCE; }, null));
        assertEquals(List.of("Evaluating prop \"value\" on Text failed: @Percent: field \"/part\" expects number but got string"),
                evaluationErrors.stream().map(OpenUIError::getMessage).toList());
        evaluationErrors.clear();
        parse("root = Text(@Percent($p))");
        assertNull(unwrap(result.evaluateRoot(context(3)).getProps().get("value")));
        assertTrue(evaluationErrors.isEmpty());
    }

    // runtime/__tests__/functions.test.ts:101
    @Test @DisplayName("run on every streamed chunk")
    void runOnEveryStreamedChunk() throws Exception {
        parseEveryPrefix();
        push("root = Text(@Percent(1");
        assertEquals("1.0%", prop("value"));
        push("2, 4))");
        assertEquals("300.0%", prop("value"));
    }

    // The view holds a function call back until its ')': 1.0% is not the call's value.
    @Test void theViewShowsAFunctionOnceItsCallCloses() throws Exception {
        push("root = Text(@Percent(1");
        assertNull(prop("value"));
        push("2, 4))");
        assertEquals("300.0%", prop("value"));
    }
}
