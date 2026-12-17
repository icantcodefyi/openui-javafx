package dev.openuifx.upstream.core;

import com.openui.lang.*;
import dev.openuifx.adapter.CoreProbe;
import org.junit.jupiter.api.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ParserTest extends CoreProbe {
    ParserTest() {
        super("""
            {
              "root": "Card",
              "schema": {
                "properties": {
                  "Card": {
                    "$ref": "#/$defs/Card"
                  },
                  "Stack": {
                    "$ref": "#/$defs/Stack"
                  },
                  "Title": {
                    "$ref": "#/$defs/Title"
                  },
                  "Table": {
                    "$ref": "#/$defs/Table"
                  }
                },
                "$defs": {
                  "Card": {
                    "properties": {
                      "children": {}
                    },
                    "required": [
                      "children"
                    ]
                  },
                  "Stack": {
                    "properties": {
                      "children": {}
                    },
                    "required": [
                      "children"
                    ]
                  },
                  "Title": {
                    "properties": {
                      "text": {}
                    },
                    "required": [
                      "text"
                    ]
                  },
                  "Table": {
                    "properties": {
                      "columns": {},
                      "rows": {}
                    },
                    "required": [
                      "columns",
                      "rows"
                    ]
                  }
                }
              }
            }
            """);
    }

    private static final String BASE = "root = Stack([a])\na = Title(\"x\")\n";
    private static final String FULL = BASE + "a = Title(\"y\")";

    private void assertTitle(String text) {
        assertEquals(List.of(Map.of("type", "Title", "props", Map.of("text", text))), children());
    }

    // parser/__tests__/entry.test.ts:14
    @Test @DisplayName("falls back to a first root-component statement, after $state, with a no-root warning")
    void fallsBackToAFirstRootComponentStatementAfterStateWithANoRootWarning() throws Exception {
        parse("$t = 1\npage = Card([t])\nt = Title(\"x\")");
        assertEquals("Card", root().getTypeName());
        assertEquals("page", root().getStatementId());
        assertEquals(List.of(), meta().getOrphaned());
        assertEquals(List.of("no-root"), codes());
        assertEquals("Warning", error().getSeverity().name());
    }

    // parser/__tests__/entry.test.ts:20
    @Test @DisplayName("falls back to a later root-component statement when children come first")
    void fallsBackToALaterRootComponentStatementWhenChildrenComeFirst() throws Exception {
        parse("t = Title(\"x\")\npage = Card([t])");
        assertEquals("Card", root().getTypeName());
        assertEquals("page", root().getStatementId());
        assertEquals(List.of(), meta().getOrphaned());
        assertEquals(List.of("no-root"), codes());
        assertEquals("Warning", error().getSeverity().name());
    }

    // parser/__tests__/entry.test.ts:27
    @Test @DisplayName("renders nothing and reports no orphans when there is no entry")
    void rendersNothingAndReportsNoOrphansWhenThereIsNoEntry() throws Exception {
        parse("t = Title(\"x\")");
        assertNull(root());
        assertEquals(List.of(), meta().getOrphaned());
        assertEquals(List.of("no-root"), codes());
        assertNull(error().getSeverity());
    }

    // parser/__tests__/entry.test.ts:36
    @Test @DisplayName("evaluates a ternary entry at runtime")
    void evaluatesATernaryEntryAtRuntime() throws Exception {
        parse("$t = true\nroot = $t ? a : b\na = Title(\"A\")\nb = Title(\"B\")");
        assertTrue(errors().isEmpty());
        var ctx = new EvaluationContext((OpenUIObject) value(Map.of("$t", false)), Map.of(), Map.of(), e -> kotlin.Unit.INSTANCE, null);
        var picked = result.evaluateRoot(ctx);
        assertEquals("Title", picked.getTypeName());
        assertEquals("B", unwrap(picked.getProps().get("text")));
    }

    // parser/__tests__/entry.test.ts:44
    @Test @DisplayName("reports an unknown @Name call as unknown-function and keeps the statement")
    void reportsAnUnknownNameCallAsUnknownFunctionAndKeepsTheStatement() throws Exception {
        parse("root = Title(\"p\" + @Foo(1))");
        assertEquals(List.of("unknown-function"), codes());
        assertEquals("p", prop("text"));
    }

    // parser/__tests__/parser.test.ts:35
    @Test @DisplayName("reports when component name is not in schema")
    void reportsWhenComponentNameIsNotInSchema() throws Exception {
        parse("root = DataTable(\"col\")");
        assertEquals(List.of("unknown-component"), codes());
        assertEquals("DataTable", error().getComponent());
    }

    // parser/__tests__/parser.test.ts:136
    @Test @DisplayName("missing-required has correct shape")
    void missingRequiredHasCorrectShape() throws Exception {
        parse("root = Stack()");
        assertEquals(List.of("missing-required"), codes());
        assertEquals("Stack", error().getComponent());
    }

    // parser/__tests__/parser.test.ts:145
    @Test @DisplayName("null-required has correct shape")
    void nullRequiredHasCorrectShape() throws Exception {
        parse("root = Stack(null)");
        assertEquals(List.of("null-required"), codes());
        assertEquals("Stack", error().getComponent());
    }

    // parser/__tests__/parser.test.ts:44
    @Test @DisplayName("drops unknown component from tree (returns null)")
    void dropsUnknownComponentFromTreeReturnsNull() throws Exception {
        parse("root = DataTable(\"col\")");
        assertNull(root());
    }

    // parser/__tests__/parser.test.ts:49
    @Test @DisplayName("reports all unknown components in a tree")
    void reportsAllUnknownComponentsInATree() throws Exception {
        parse("root = Stack([Ghost(\"a\")])\n");
        assertEquals(List.of("unknown-component"), codes());
    }

    // parser/__tests__/parser.test.ts:54
    @Test @DisplayName("does not report for known component names")
    void doesNotReportForKnownComponentNames() throws Exception {
        parse("root = Stack([\"hello\"])");
        assertEquals(List.of(), codes());
    }

    // parser/__tests__/parser.test.ts:64
    @Test @DisplayName("reports excess-args error but still renders with valid args")
    void reportsExcessArgsErrorButStillRendersWithValidArgs() throws Exception {
        parse("root = Title(\"hello\", \"extra\")");
        assertEquals(List.of("excess-args"), codes());
        assertEquals("hello", prop("text"));
    }

    // parser/__tests__/parser.test.ts:72
    @Test @DisplayName("excess-args message lists count")
    void excessArgsMessageListsCount() throws Exception {
        parse("root = Title(\"hello\", \"extra\", \"more\")");
        assertEquals(List.of("excess-args"), codes());
        assertTrue(error().getMessage().contains("2 excess dropped"), error().getMessage());
    }

    // parser/__tests__/parser.test.ts:79
    @Test @DisplayName("does not report when arg count matches param count")
    void doesNotReportWhenArgCountMatchesParamCount() throws Exception {
        parse("root = Title(\"hello\")");
        assertEquals(List.of(), codes());
        parse("root = Table([], [])");
        assertEquals(List.of(), codes());
    }

    // parser/__tests__/parser.test.ts:83
    @Test @DisplayName("does not report when fewer args than params (handled by missing-required)")
    void doesNotReportWhenFewerArgsThanParamsHandledByMissingRequired() throws Exception {
        parse("root = Table([])");
        assertEquals(List.of("missing-required"), codes());
    }

    // parser/__tests__/parser.test.ts:91
    @Test @DisplayName("tracks unresolved refs in meta.unresolved (one-shot)")
    void tracksUnresolvedRefsInMetaUnresolvedOneShot() throws Exception {
        parse("root = Stack([tbl])");
        assertEquals(List.of("tbl"), meta().getUnresolved());
    }

    // parser/__tests__/parser.test.ts:96
    @Test @DisplayName("does not produce errors for unresolved refs")
    void doesNotProduceErrorsForUnresolvedRefs() throws Exception {
        parse("root = Stack([tbl])");
        assertEquals(List.of(), codes());
    }

    // parser/__tests__/parser.test.ts:101
    @Test @DisplayName("clears unresolved when ref is defined")
    void clearsUnresolvedWhenRefIsDefined() throws Exception {
        parse("root = Stack([tbl])\ntbl = Title(\"hello\")");
        assertTrue(meta().getUnresolved().isEmpty());
    }

    // parser/__tests__/parser.test.ts:110
    @Test @DisplayName("tracks unresolved refs mid-stream without errors")
    void tracksUnresolvedRefsMidStreamWithoutErrors() throws Exception {
        push("root = Stack([tbl])\n");
        assertEquals(List.of("tbl"), meta().getUnresolved());
        assertEquals(List.of(), codes());
    }

    // parser/__tests__/parser.test.ts:117
    @Test @DisplayName("resolves automatically when ref is defined in a later chunk")
    void resolvesAutomaticallyWhenRefIsDefinedInALaterChunk() throws Exception {
        push("root = Stack([tbl])\n");
        assertEquals(List.of("tbl"), meta().getUnresolved());
        assertEquals(List.of(), codes());
        push("tbl = Title(\"hello\")\n");
        assertTrue(meta().getUnresolved().isEmpty());
    }

    // parser/__tests__/parser.test.ts:124
    @Test @DisplayName("keeps unresolved refs in meta.unresolved at end of stream")
    void keepsUnresolvedRefsInMetaUnresolvedAtEndOfStream() throws Exception {
        push("root = Stack([tbl])\n");
        assertEquals(List.of("tbl"), meta().getUnresolved());
        assertEquals(List.of(), codes());
        finish();
        assertEquals(List.of("tbl"), meta().getUnresolved());
        assertEquals(List.of(), codes());
    }

    // parser/__tests__/parser.test.ts:158
    @Test @DisplayName("drops unresolved refs from children arrays")
    void dropsUnresolvedRefsFromChildrenArrays() throws Exception {
        parse("root = Stack([missing, t1])\nt1 = Title(\"ok\")");
        assertTitle("ok");
    }

    // parser/__tests__/parser.test.ts:165
    @Test @DisplayName("drops invalid components (missing required props) from arrays")
    void dropsInvalidComponentsMissingRequiredPropsFromArrays() throws Exception {
        parse("root = Stack([bad, good])\nbad = Title()\ngood = Title(\"ok\")");
        assertTitle("ok");
    }

    // parser/__tests__/parser.test.ts:172
    @Test @DisplayName("drops unknown components from arrays")
    void dropsUnknownComponentsFromArrays() throws Exception {
        parse("root = Stack([u, t1])\nu = Ghost(\"x\")\nt1 = Title(\"ok\")");
        assertTitle("ok");
    }

    // parser/__tests__/parser.test.ts:179
    @Test @DisplayName("preserves null literals in arrays")
    void preservesNullLiteralsInArrays() throws Exception {
        parse("root = Stack([null, null])");
        assertEquals(Arrays.asList(null, null), children());
    }

    // parser/__tests__/parser.test.ts:185
    @Test @DisplayName("streaming: unresolved refs fill in when defined later")
    void streamingUnresolvedRefsFillInWhenDefinedLater() throws Exception {
        push("root = Stack([t1, t2])\nt1 = Title(\"first\")\n");
        assertTitle("first");
        push("t2 = Title(\"second\")\n");
        assertEquals(2, children().size());
    }

    // parser/__tests__/parser.test.ts:197
    @Test @DisplayName("detects unreachable statements on complete parse")
    void detectsUnreachableStatementsOnCompleteParse() throws Exception {
        parse("root = Stack([t1])\nt1 = Title(\"used\")\norphan = Title(\"unused\")");
        assertEquals(List.of("orphan"), meta().getOrphaned().stream().sorted().toList());
    }

    // parser/__tests__/parser.test.ts:207
    @Test @DisplayName("no orphans when all statements are reachable")
    void noOrphansWhenAllStatementsAreReachable() throws Exception {
        parse("root = Stack([t1, t2])\nt1 = Title(\"a\")\nt2 = Title(\"b\")");
        assertEquals(List.of(), meta().getOrphaned().stream().sorted().toList());
    }

    // parser/__tests__/parser.test.ts:212
    @Test @DisplayName("orphaned computed during streaming too")
    void orphanedComputedDuringStreamingToo() throws Exception {
        push("root = Stack([t1])\nt1 = Title(\"a\")\norphan = Title(\"stray\")\n");
        assertEquals(List.of("orphan"), meta().getOrphaned().stream().sorted().toList());
    }

    // parser/__tests__/parser.test.ts:220
    @Test @DisplayName("detects multiple orphaned statements")
    void detectsMultipleOrphanedStatements() throws Exception {
        parse("root = Stack([t1])\nt1 = Title(\"used\")\na = Title(\"x\")\nb = Title(\"y\")");
        assertEquals(List.of("a", "b"), meta().getOrphaned().stream().sorted().toList());
    }

    // parser/__tests__/parser.test.ts:230
    @Test @DisplayName("deeply nested refs are not orphaned")
    void deeplyNestedRefsAreNotOrphaned() throws Exception {
        parse("root = Stack([t1])\nt1 = Table([col], rows)\ncol = Title(\"Name\")\nrows = [[\"Alice\"]]");
        assertEquals(List.of(), meta().getOrphaned().stream().sorted().toList());
    }

    // parser/__tests__/parser.test.ts:240
    @Test @DisplayName("preserves js markdown fences inside strings")
    void preservesJsMarkdownFencesInsideStrings() throws Exception {
        parse("root = Title(\"```js\\nconsole.log(\\\"Hello World\\\");\\n```\")");
        assertEquals(List.of(), codes());
        assertEquals("```js\nconsole.log(\"Hello World\");\n```", prop("text"));
    }

    // parser/__tests__/parser.test.ts:248
    @Test @DisplayName("preserves python fenced code blocks inside strings")
    void preservesPythonFencedCodeBlocksInsideStrings() throws Exception {
        parse("root = Title(\"```python\\nprint('hi')\\n```\")");
        assertEquals(List.of(), codes());
        assertEquals("```python\nprint('hi')\n```", prop("text"));
    }

    // parser/__tests__/parser.test.ts:256
    @Test @DisplayName("preserves // inside multiline strings")
    void preservesSlashesInsideMultilineStrings() throws Exception {
        parse("root = Title(\"\nHello // World\nhttps://example.com/\n\")");
        assertEquals(List.of(), codes());
        assertEquals("\nHello // World\nhttps://example.com/\n", prop("text"));
    }

    // parser/__tests__/parser.test.ts:267
    @Test @DisplayName("preserves # inside multiline strings")
    void preservesHashInsideMultilineStrings() throws Exception {
        parse("root = Title(\"\nHello # World\nhttps://example.com/\n\")");
        assertEquals(List.of(), codes());
        assertEquals("\nHello # World\nhttps://example.com/\n", prop("text"));
    }

    // parser/__tests__/parser.test.ts:278
    @Test @DisplayName("does not treat apostrophes as string delimiters when stripping fences")
    void doesNotTreatApostrophesAsStringDelimitersWhenStrippingFences() throws Exception {
        parse("Here's the code:\n```js\nroot = Title(\"hello\")\n```");
        assertEquals(List.of(), codes());
        assertEquals("hello", prop("text"));
    }

    // parser/__tests__/parser.test.ts:316
    @Test @DisplayName("parse() last-wins with and without a trailing newline")
    void parseLastWinsWithAndWithoutATrailingNewline() throws Exception {
        for (String source : List.of(FULL, FULL + "\n")) {
            parse(source);
            assertTitle("y");
            finish();
        }
    }

    // parser/__tests__/parser.test.ts:321
    @Test @DisplayName("stream parser last-wins for a single push, matching parse()")
    void streamParserLastWinsForASinglePushMatchingParse() throws Exception {
        for (String source : List.of(FULL, FULL + "\n")) {
            push(source);
            assertTitle("y");
            finish();
        }
    }

    // parser/__tests__/parser.test.ts:326
    @Test @DisplayName("stream parser last-wins line-by-line and character-by-character")
    void streamParserLastWinsLineByLineAndCharacterByCharacter() throws Exception {
        for (String source : List.of(FULL, FULL + "\n")) {
            for (char ch : source.toCharArray()) push(String.valueOf(ch));
            assertTitle("y");
            finish();
        }
        for (String line : FULL.split("\n")) push(line + "\n");
        assertTitle("y");
    }

    // parser/__tests__/parser.test.ts:346
    @Test @DisplayName("stream parser last-wins across a two-chunk split")
    void streamParserLastWinsAcrossATwoChunkSplit() throws Exception {
        for (String source : List.of(FULL, FULL + "\n")) {
            push(BASE);
            push(source.substring(BASE.length()));
            assertTitle("y");
            finish();
        }
    }

    // parser/__tests__/parser.test.ts:361
    @Test @DisplayName("stream parser last-wins via set(), matching the renderer path")
    void streamParserLastWinsViaSetMatchingTheRendererPath() throws Exception {
        for (String source : List.of(FULL, FULL + "\n")) {
            parse(source);
            assertTitle("y");
            finish();
        }
    }

    // parser/__tests__/parser.test.ts:366
    @Test @DisplayName("does not let an incomplete pending redefinition clobber a completed statement")
    void doesNotLetAnIncompletePendingRedefinitionClobberACompletedStatement() throws Exception {
        push(BASE);
        push("a = Title(\"y");
        assertTitle("x");
        push("\")\n");
        assertTitle("y");
    }
}
