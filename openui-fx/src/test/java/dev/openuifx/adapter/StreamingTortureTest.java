package dev.openuifx.adapter;

import com.openui.lang.Library;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.*;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

/**
 * Streaming torture suite exercising OpenUIView end-to-end under headless Monocle
 * with messy LLM output, exhaustive chunk boundaries, large programs, mid-stream
 * interactions, resets, and background-thread concurrency.
 */
class StreamingTortureTest {
    private static final Library STD_LIBRARY = StandardLibrary.load();
    private static final Path DEMOS_DIR = resolveDemosDir();

    private static Path resolveDemosDir() {
        Path fromSubmodule = Path.of("../examples/src/main/resources/dev/openuifx/examples/demos");
        if (Files.isDirectory(fromSubmodule)) return fromSubmodule.toAbsolutePath().normalize();
        Path fromRoot = Path.of("examples/src/main/resources/dev/openuifx/examples/demos");
        if (Files.isDirectory(fromRoot)) return fromRoot.toAbsolutePath().normalize();
        throw new IllegalStateException("Cannot locate demos directory from " + Path.of("").toAbsolutePath());
    }

    static List<Path> demoFiles() throws IOException {
        try (var stream = Files.list(DEMOS_DIR)) {
            List<Path> files = stream
                    .filter(p -> p.getFileName().toString().endsWith(".openui"))
                    .sorted()
                    .toList();
            assertEquals(7, files.size(), () -> "Expected 7 demo files in " + DEMOS_DIR + ", found " + files);
            return files;
        }
    }

    // ── 1. Every demo program split at EVERY UTF-8 byte boundary ─────────────

    @TestFactory
    Stream<DynamicTest> demoProgramsEveryByteBoundary() throws IOException {
        return demoFiles().stream().map(file -> dynamicTest(
                "byte-splits/" + file.getFileName(),
                () -> verifyEveryByteBoundary(file)));
    }

    private void verifyEveryByteBoundary(Path file) throws Exception {
        byte[] bytes = Files.readAllBytes(file);
        String source = new String(bytes, StandardCharsets.UTF_8);
        fx(() -> {
            var registry = standardTestRegistry(null);
            Snapshot expected = renderBatch(source, registry);

            var view = new OpenUIView(STD_LIBRARY, registry);
            for (int split = 0; split <= bytes.length; split++) {
                final int splitIndex = split;
                String[] parts = decodeTwoByteChunks(bytes, splitIndex);
                view.reset();
                view.push(parts[0]);
                view.flush();
                view.push(parts[1]);
                view.flush();
                view.finish();
                view.flush();

                assertFalse(view.isStreaming(), "still streaming after finish at byte " + splitIndex);
                Snapshot actual = Snapshot.capture(view);
                assertEquals(expected, actual,
                        () -> file.getFileName() + " diverged at byte split " + splitIndex + "/" + bytes.length);
            }
        });
    }

    // ── 2. Every demo program at seeded random chunk sizes ───────────────────

    @TestFactory
    Stream<DynamicTest> demoProgramsRandomChunkSizes() throws IOException {
        return demoFiles().stream().map(file -> dynamicTest(
                "random-chunks/" + file.getFileName(),
                () -> verifyRandomChunkSizes(file)));
    }

    private void verifyRandomChunkSizes(Path file) throws Exception {
        String source = Files.readString(file, StandardCharsets.UTF_8);
        fx(() -> {
            var batchRegistry = standardTestRegistry(null);
            Snapshot expected = renderBatch(source, batchRegistry);

            int[] maxChunkSizes = {1, 3, 7, 16, 64};
            for (int trial = 0; trial < maxChunkSizes.length; trial++) {
                int maxChunk = maxChunkSizes[trial];
                var counters = new ReuseCounters();
                var registry = standardTestRegistry(counters);
                var view = new OpenUIView(STD_LIBRARY, registry);
                var rng = new Random(0x5EED_0000L + trial * 31L + file.getFileName().toString().hashCode());

                int pos = 0;
                while (pos < source.length()) {
                    int step = 1 + rng.nextInt(maxChunk);
                    int end = Math.min(source.length(), pos + step);
                    view.push(source.substring(pos, end));
                    view.flush();
                    assertTrue(view.isStreaming(), "expected streaming mid-stream");
                    pos = end;
                }
                view.finish();
                view.flush();

                assertFalse(view.isStreaming());
                assertEquals(expected, Snapshot.capture(view),
                        () -> file.getFileName() + " diverged for random trial maxChunk=" + maxChunk);
                assertTrue(counters.updates.get() > counters.creates.get(),
                        () -> "expected significant node reuse for " + file.getFileName()
                                + " (creates=" + counters.creates.get() + ", updates=" + counters.updates.get() + ")");
            }
        });
    }

    // ── 3. Markdown fences and prose before/after code ───────────────────────

    @Test
    void markdownFencesAndProseAroundCode() throws Exception {
        String coreProgram = """
                root = Stack([hdr, body], "column", "m")
                hdr = CardHeader("Deploy status", "All regions healthy")
                body = TextContent("Latency is within budget.")
                """;
        String[] messyOutputs = {
                // Fenced with openui language tag + prose before and after
                "Sure! Here is the status dashboard:\n\n```openui\n" + coreProgram + "```\n\nLet me know if you want more detail.",
                // Plain triple-backtick fence + prose
                "Looking into that now.\n```\n" + coreProgram + "```\nDone.",
                // Multiple fenced blocks with commentary between them + unclosed final fence
                "Part one:\n```openui\nroot = Stack([hdr, body], \"column\", \"m\")\nhdr = CardHeader(\"Deploy status\", \"All regions healthy\")\n```\nAnd the body:\n```openui\nbody = TextContent(\"Latency is within budget.\")\n",
                // Prose only without any fences (invalid program, must not crash)
                "I cannot produce a dashboard right now because the service is offline.",
                // Mixed prose before valid statements without fence
                "Here is the output:\nroot = Stack([hdr])\nhdr = TextContent(\"Recovered\")\n"
        };

        fx(() -> {
            var registry = standardTestRegistry(null);
            Snapshot cleanExpected = renderBatch(coreProgram, registry);

            for (int c = 0; c < messyOutputs.length; c++) {
                String messy = messyOutputs[c];
                Snapshot batchExpected = renderBatch(messy, registry);
                if (c < 3) {
                    assertEquals(cleanExpected.tree, batchExpected.tree,
                            "fenced case " + c + " should produce identical tree to clean program");
                    assertTrue(batchExpected.errors.isEmpty(), "fenced case " + c + " errors: " + batchExpected.errors);
                }

                // Every 2-chunk char split
                var view = new OpenUIView(STD_LIBRARY, registry);
                for (int i = 0; i <= messy.length(); i++) {
                    view.reset();
                    view.push(messy.substring(0, i));
                    view.flush();
                    view.push(messy.substring(i));
                    view.flush();
                    view.finish();
                    view.flush();
                    assertEquals(batchExpected, Snapshot.capture(view),
                            "messy case " + c + " diverged at split " + i);
                }

                // Random small chunks (1..5 chars)
                var rng = new Random(1000L + c);
                view.reset();
                for (int pos = 0; pos < messy.length(); ) {
                    int end = Math.min(messy.length(), pos + 1 + rng.nextInt(5));
                    view.push(messy.substring(pos, end));
                    view.flush();
                    pos = end;
                }
                view.finish();
                view.flush();
                assertEquals(batchExpected, Snapshot.capture(view), "messy case " + c + " random chunks diverged");
            }
        });
    }

    // ── 4. CRLF line endings including split between \r and \n ───────────────

    @Test
    void crlfLineEndingsIncludingSplitBetweenCrAndLf() throws Exception {
        List<Path> demos = demoFiles();
        Map<String, String> demoSources = new LinkedHashMap<>();
        for (Path demo : demos) {
            demoSources.put(demo.getFileName().toString(), Files.readString(demo, StandardCharsets.UTF_8));
        }
        fx(() -> {
            var registry = standardTestRegistry(null);
            for (var entry : demoSources.entrySet()) {
                String name = entry.getKey();
                String lf = entry.getValue();
                String crlf = lf.replace("\r\n", "\n").replace("\n", "\r\n");

                Snapshot lfExpected = renderBatch(lf, registry);
                Snapshot crlfExpected = renderBatch(crlf, registry);
                assertEquals(lfExpected.tree, crlfExpected.tree,
                        "CRLF tree should match LF tree for " + name);
                assertEquals(lfExpected.errors, crlfExpected.errors,
                        "CRLF errors should match LF errors for " + name);

                // Split specifically between every \r and \n
                var view = new OpenUIView(STD_LIBRARY, registry);
                int pos = 0;
                while (pos < crlf.length()) {
                    int rn = crlf.indexOf("\r\n", pos);
                    if (rn < 0) {
                        view.push(crlf.substring(pos));
                        view.flush();
                        break;
                    }
                    // End chunk right AFTER '\r', start next chunk AT '\n'
                    view.push(crlf.substring(pos, rn + 1));
                    view.flush();
                    pos = rn + 1;
                }
                view.finish();
                view.flush();
                assertEquals(crlfExpected, Snapshot.capture(view),
                        "CRLF split between \\r and \\n failed for " + name);

                // Also verify random small chunks on CRLF
                var rng = new Random(0xC41F + name.hashCode());
                view.reset();
                for (int i = 0; i < crlf.length(); ) {
                    int end = Math.min(crlf.length(), i + 1 + rng.nextInt(6));
                    view.push(crlf.substring(i, end));
                    view.flush();
                    i = end;
                }
                view.finish();
                view.flush();
                assertEquals(crlfExpected, Snapshot.capture(view),
                        "CRLF random chunks failed for " + name);
            }
        });
    }

    // ── 5. Unicode & emoji in strings (including mid-surrogate splits) ───────

    @Test
    void unicodeAndEmojiInStringsIncludingMidSurrogateSplits() throws Exception {
        String source = """
                root = Stack([h, t1, t2, tbl], "column", "m")
                h = CardHeader("東京 → Kyoto 🚄", "Café · résumé · ¥12,500 · €80")
                t1 = TextContent("Launch 🚀 ready! Family: 👨‍👩‍👧‍👦 Flag: 🇯🇵 Heart: \\u2764")
                t2 = TextContent("Math: ∑(xᵢ²) ≤ ∞ — Greek: αβγδ — Arabic: مرحبا")
                tbl = Table([
                  Col("City", ["東京", "München", "São Paulo", "🚀 Orbit"]),
                  Col("Note", ["晴れ ☀️", "Regen 🌧️", "Nublado ⛅", "Zero-G 🧑‍🚀"])
                ])
                """;
        fx(() -> {
            var registry = standardTestRegistry(null);
            Snapshot expected = renderBatch(source, registry);
            assertTrue(expected.errors.isEmpty(), () -> "Unexpected errors: " + expected.errors);

            var view = new OpenUIView(STD_LIBRARY, registry);

            // 1 UTF-16 char at a time — intentionally splits surrogate pairs across push() calls
            for (int i = 0; i < source.length(); i++) {
                view.push(source.substring(i, i + 1));
                view.flush();
            }
            view.finish();
            view.flush();
            assertEquals(expected, Snapshot.capture(view), "1-char-at-a-time unicode stream diverged");

            // Every 2-chunk UTF-16 boundary (including right between high and low surrogates)
            for (int i = 0; i <= source.length(); i++) {
                view.reset();
                view.push(source.substring(0, i));
                view.flush();
                view.push(source.substring(i));
                view.flush();
                view.finish();
                view.flush();
                assertEquals(expected, Snapshot.capture(view), "2-chunk unicode split diverged at " + i);
            }

            // Every UTF-8 byte boundary via streaming decoder
            byte[] utf8 = source.getBytes(StandardCharsets.UTF_8);
            for (int b = 0; b <= utf8.length; b++) {
                String[] parts = decodeTwoByteChunks(utf8, b);
                view.reset();
                view.push(parts[0]);
                view.flush();
                view.push(parts[1]);
                view.flush();
                view.finish();
                view.flush();
                assertEquals(expected, Snapshot.capture(view), "UTF-8 byte split diverged at " + b);
            }
        });
    }

    // ── 6. Stream truncated mid-statement then finish() ──────────────────────

    @Test
    void truncatedMidStatementThenFinish() throws Exception {
        String[] truncatedCases = {
                "",
                "root = ",
                "root = Stack([hdr])\nhdr = TextContent(\"Unclosed string",
                "root = Stack([hdr])\nhdr = TextContent(\"Trailing escape\\",
                "root = Stack([hdr])\nhdr = TextContent(\"Hex escape \\u26",
                "root = Stack([hdr])\nhdr = TextCon",
                "root = Stack([CardHeader(\"Title\", ",
                "root = Stack([t])\nt = Table([Col(\"A\", [1, 2, ",
                "$x = 1 + \nroot = Stack([TextContent(\"ok\")])",
                "root = Stack([q])\nq = Query(\"find\", {filter: \"abc",
                "root = Stack([hdr, missing])\nhdr = TextContent(\"Valid\")\nmissing = Card([TextContent(\"Half",
                "```openui\nroot = Stack([a])\na = TextContent(\"Inside unclosed fence"
        };

        fx(() -> {
            var registry = standardTestRegistry(null);
            for (int i = 0; i < truncatedCases.length; i++) {
                String truncated = truncatedCases[i];
                Snapshot expected = renderBatch(truncated, registry);

                var view = new OpenUIView(STD_LIBRARY, registry);
                // Stream in 3-char chunks, then call finish() abruptly
                if (truncated.isEmpty()) {
                    view.push("");
                    view.flush();
                } else {
                    for (int pos = 0; pos < truncated.length(); pos += 3) {
                        view.push(truncated.substring(pos, Math.min(truncated.length(), pos + 3)));
                        view.flush();
                    }
                }
                view.finish();
                view.flush();

                assertFalse(view.isStreaming(), "case " + i + " still streaming after finish");
                assertEquals(expected, Snapshot.capture(view), "truncated case " + i + " diverged");
            }
        });
    }

    // ── 7. Unknown component names ───────────────────────────────────────────

    @Test
    void unknownComponentNamesRenderPlaceholdersWithoutBreakingSiblings() throws Exception {
        fx(() -> {
            var registry = standardTestRegistry(null);
            var view = new OpenUIView(STD_LIBRARY, registry);
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);

            // Unknown nested alongside valid components
            String nested = """
                    root = Stack([ok1, ghost, ok2])
                    ok1 = TextContent("Before")
                    ghost = QuantumFluxWidget("warp", 9)
                    ok2 = TextContent("After")
                    """;
            Snapshot expectedNested = renderBatch(nested, registry, true);
            for (int pos = 0; pos < nested.length(); pos += 5) {
                view.push(nested.substring(pos, Math.min(nested.length(), pos + 5)));
                view.flush();
            }
            view.finish();
            view.flush();
            assertEquals(expectedNested, Snapshot.capture(view));
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getCode() == OpenUIErrorCode.UnknownComponent
                    && "QuantumFluxWidget".equals(e.getComponent())));
            assertNotNull(findLabelContaining(view, "QuantumFluxWidget"));
            assertNotNull(findLabelContaining(view, "Before"));
            assertNotNull(findLabelContaining(view, "After"));

            // Unknown at root
            String unknownRoot = "root = MadeUpRoot(\"hello\")";
            Snapshot expectedRoot = renderBatch(unknownRoot, registry, true);
            view.reset();
            view.push("root = MadeUp");
            view.flush();
            view.push("Root(\"hello\")");
            view.flush();
            view.finish();
            view.flush();
            assertEquals(expectedRoot, Snapshot.capture(view));
            assertNotNull(findLabelContaining(view, "MadeUpRoot"));

            // Reset removes placeholder labels cleanly
            view.reset();
            view.flush();
            assertTrue(view.getChildren().isEmpty());
            assertTrue(view.getErrors().isEmpty());
        });
    }

    // ── 8. Duplicated statements and redefinitions ───────────────────────────

    @Test
    void duplicatedStatementsAndRedefinitionsFollowLastWinsRule() throws Exception {
        fx(() -> {
            var registry = standardTestRegistry(null);
            var view = new OpenUIView(STD_LIBRARY, registry);

            // Same statement redefined 3 times, ending in an unclosed string (Rule 7)
            view.push("root = Stack([title, note])\ntitle = TextContent(\"First\")\nnote = TextContent(\"Keep\")\n");
            view.flush();
            Label titleLabel = findLabelContaining(view, "First");
            assertNotNull(titleLabel);

            view.push("title = TextContent(\"Second\")\n");
            view.flush();
            assertSame(titleLabel, findLabelContaining(view, "Second"), "redefined same-type node should reuse Label");

            // Partial redefinition at tail stays pending during streaming
            view.push("title = TextContent(\"Third");
            view.flush();
            assertTrue(view.isStreaming());
            assertEquals("Second", titleLabel.getText(), "pending redefinition must not overwrite completed statement mid-stream");

            // At finish, final redefinition wins and still reuses the Label
            view.finish();
            view.flush();
            assertFalse(view.isStreaming());
            assertSame(titleLabel, findLabelContaining(view, "Third"));
            assertEquals("Third", titleLabel.getText());

            // Verify final state equals batch parse
            Snapshot expected = renderBatch(view.getText(), registry);
            assertEquals(expected, Snapshot.capture(view));

            // Redefinition that changes component type cleanly replaces node
            String typeSwap = """
                    root = Stack([slot])
                    slot = TextContent("As text")
                    slot = CardHeader("As header", "Subtitle")
                    """;
            Snapshot expectedSwap = renderBatch(typeSwap, registry);
            view.reset();
            for (int pos = 0; pos < typeSwap.length(); pos += 7) {
                view.push(typeSwap.substring(pos, Math.min(typeSwap.length(), pos + 7)));
                view.flush();
            }
            view.finish();
            view.flush();
            assertEquals(expectedSwap, Snapshot.capture(view));
        });
    }

    // ── 9. Very long strings ─────────────────────────────────────────────────

    @Test
    void veryLongStringStreamsWithoutExceptionOrNodeReplacement() throws Exception {
        StringBuilder payload = new StringBuilder(100_000);
        String unit = "OpenUI streaming stress line — αβγ 🚀 0123456789\\n";
        while (payload.length() < 96_000) {
            payload.append(unit);
        }
        String source = "root = Stack([big])\nbig = TextContent(\"" + payload + "\")\n";

        fx(() -> {
            var registry = standardTestRegistry(null);
            Snapshot expected = renderBatch(source, registry);
            assertTrue(expected.errors.isEmpty(), () -> "Errors: " + expected.errors);

            var view = new OpenUIView(STD_LIBRARY, registry);
            Label firstMounted = null;
            int chunkSize = 4096;
            for (int pos = 0; pos < source.length(); pos += chunkSize) {
                view.push(source.substring(pos, Math.min(source.length(), pos + chunkSize)));
                view.flush();
                Label current = findFirst(view, Label.class);
                if (firstMounted == null) {
                    firstMounted = current;
                } else if (current != null) {
                    assertSame(firstMounted, current, "long string streaming must reuse the same Label node");
                }
            }
            view.finish();
            view.flush();

            assertNotNull(firstMounted);
            assertEquals(expected, Snapshot.capture(view));
            assertTrue(firstMounted.getText().length() > 90_000);
        });
    }

    // ── 10. 5,000-row Table and 200-statement program ────────────────────────

    @Test
    void fiveThousandRowTableStreamsCleanly() throws Exception {
        int rows = 5_000;
        StringBuilder ids = new StringBuilder(rows * 8);
        StringBuilder names = new StringBuilder(rows * 14);
        StringBuilder vals = new StringBuilder(rows * 6);
        StringBuilder statuses = new StringBuilder(rows * 10);
        for (int i = 0; i < rows; i++) {
            if (i > 0) {
                ids.append(',');
                names.append(',');
                vals.append(',');
                statuses.append(',');
            }
            ids.append('"').append("ROW-").append(i).append('"');
            names.append('"').append("Service ").append(i).append('"');
            vals.append(i * 3 + 17);
            statuses.append(i % 2 == 0 ? "\"ok\"" : "\"warn\"");
        }
        String source = "root = Stack([tbl], \"column\", \"m\")\n"
                + "tbl = Table([c1, c2, c3, c4])\n"
                + "c1 = Col(\"ID\", [" + ids + "])\n"
                + "c2 = Col(\"Service\", [" + names + "])\n"
                + "c3 = Col(\"Latency\", [" + vals + "], \"number\")\n"
                + "c4 = Col(\"Status\", [" + statuses + "])\n";

        fx(() -> {
            var registry = standardTestRegistry(null);
            Snapshot expected = renderBatch(source, registry);
            assertTrue(expected.errors.isEmpty(), () -> "Errors: " + expected.errors);

            var view = new OpenUIView(STD_LIBRARY, registry);
            // Stream in ~16 KB chunks (about 15-20 flushes across the 5000-row table)
            int chunkSize = 16_384;
            for (int pos = 0; pos < source.length(); pos += chunkSize) {
                view.push(source.substring(pos, Math.min(source.length(), pos + chunkSize)));
                view.flush();
            }
            view.finish();
            view.flush();

            assertFalse(view.isStreaming());
            assertEquals(expected, Snapshot.capture(view));
            Node tableNode = view.lookup("#tbl");
            assertNotNull(tableNode);
            assertEquals(rows, tableNode.getProperties().get("test.rowCount"));
        });
    }

    @Test
    void twoHundredStatementProgramStreamsCleanly() throws Exception {
        int count = 200;
        StringBuilder sb = new StringBuilder(16_000);
        sb.append("root = Stack([");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(", ");
            sb.append("s").append(i);
        }
        sb.append("], \"column\", \"s\")\n");
        for (int i = 0; i < count; i++) {
            if (i % 4 == 0) {
                sb.append("s").append(i).append(" = CardHeader(\"Section ").append(i)
                        .append("\", \"Subtitle ").append(i).append("\")\n");
            } else if (i % 4 == 1) {
                sb.append("s").append(i).append(" = TextCallout(\"info\", \"Notice ").append(i)
                        .append("\", \"Body for item ").append(i).append("\")\n");
            } else if (i % 4 == 2) {
                sb.append("s").append(i).append(" = Card([TextContent(\"Card body ").append(i).append("\")])\n");
            } else {
                sb.append("s").append(i).append(" = TextContent(\"Statement ").append(i).append(" value\")\n");
            }
        }
        String source = sb.toString();

        fx(() -> {
            var counters = new ReuseCounters();
            var batchRegistry = standardTestRegistry(null);
            Snapshot expected = renderBatch(source, batchRegistry);
            assertTrue(expected.errors.isEmpty(), () -> "Errors: " + expected.errors);

            var streamRegistry = standardTestRegistry(counters);
            var view = new OpenUIView(STD_LIBRARY, streamRegistry);
            var rng = new Random(200_200L);
            for (int pos = 0; pos < source.length(); ) {
                int end = Math.min(source.length(), pos + 32 + rng.nextInt(96));
                view.push(source.substring(pos, end));
                view.flush();
                pos = end;
            }
            view.finish();
            view.flush();

            assertFalse(view.isStreaming());
            assertEquals(expected, Snapshot.capture(view));
            assertTrue(counters.updates.get() > counters.creates.get(),
                    "200-statement stream should reuse mounted nodes");
        });
    }

    // ── 11. Interaction during streaming: Input preserves text, caret, focus ─

    @Test
    void inputInteractionDuringStreamingPreservesTextCaretAndFocus() throws Exception {
        AtomicReference<Stage> stageRef = new AtomicReference<>();
        AtomicReference<OpenUIView> viewRef = new AtomicReference<>();
        AtomicReference<TextField> inputRef = new AtomicReference<>();
        try {
            fx(() -> {
                var registry = standardTestRegistry(null);
                var view = new OpenUIView(STD_LIBRARY, registry);
                var stage = new Stage();
                stage.setScene(new Scene(new ScrollPane(view), 500, 320));
                stage.show();
                stageRef.set(stage);
                viewRef.set(view);

                // Push root with an unresolved earlier sibling (banner), form with bound Input, and unresolved tail
                view.push("""
                        $note = "initial"
                        root = Stack([banner, card, tail], "column", "m")
                        card = Card([Form("shift", Buttons([]), [entry])])
                        entry = FormControl("Handover", Input("note", "Next action", "text", {required: true}, $note))
                        """);
                view.flush();
                assertTrue(view.isStreaming());

                TextField tf = findFirst(view, TextField.class);
                assertNotNull(tf);
                assertEquals("initial", tf.getText());
                tf.requestFocus();
                tf.setText("Typed mid-stream!");
                tf.selectRange(12, 5);
                inputRef.set(tf);
            });

            fx(() -> {
                var stage = stageRef.get();
                var view = viewRef.get();
                var tf = inputRef.get();
                assertSame(tf, stage.getScene().getFocusOwner(), "TextField should own focus");

                // Stream chunks that resolve earlier sibling, redefine default $note, and resolve tail
                String[] laterChunks = {
                        "banner = CardHeader(\"Live\", \"Streaming\")\n",
                        "$note = \"overwritten default\"\n",
                        "tail = TextContent(\"Appended line ",
                        "while user is typing\")\n"
                };
                for (String chunk : laterChunks) {
                    view.push(chunk);
                    view.flush();
                    assertSame(tf, findFirst(view, TextField.class), "Input node must not be replaced on chunk: " + chunk);
                    assertSame(tf, stage.getScene().getFocusOwner(), "Focus lost on chunk: " + chunk);
                    assertEquals("Typed mid-stream!", tf.getText(), "Text clobbered on chunk: " + chunk);
                    assertEquals(12, tf.getAnchor(), "Selection anchor lost on chunk: " + chunk);
                    assertEquals(5, tf.getCaretPosition(), "Caret position lost on chunk: " + chunk);
                }

                // Finish the stream — focus, caret, and user text must STILL survive
                view.finish();
                view.flush();
                assertFalse(view.isStreaming());
                assertSame(tf, findFirst(view, TextField.class));
                assertSame(tf, stage.getScene().getFocusOwner());
                assertEquals("Typed mid-stream!", tf.getText());
                assertEquals(12, tf.getAnchor());
                assertEquals(5, tf.getCaretPosition());
                assertEquals("Typed mid-stream!", view.getState().get("$note"));
            });
        } finally {
            fx(() -> {
                if (viewRef.get() != null) {
                    viewRef.get().reset();
                    viewRef.get().flush();
                }
                if (stageRef.get() != null) stageRef.get().close();
            });
        }
    }

    // ── 12. Interaction during streaming: Tab selection stays selected ────────

    @Test
    void tabSelectionMidStreamStaysSelectedAcrossLaterChunksAndFinish() throws Exception {
        fx(() -> {
            var registry = standardTestRegistry(null);
            registry.register("Tabs", new TabsRenderer(true));
            var view = new OpenUIView(STD_LIBRARY, registry);
            var stage = new Stage();
            stage.setScene(new Scene(new ScrollPane(view), 500, 320));
            stage.show();
            try {
                // Stream Tabs with 2 tabs initially
                view.push("""
                        root = Stack([tabs, footer], "column", "m")
                        tabs = Tabs([tabA, tabB, tabC])
                        tabA = TabItem("a", "Overview", [a1])
                        a1 = TextContent("Alpha content")
                        tabB = TabItem("b", "Details", [b1])
                        b1 = TextContent("Beta content")
                        """);
                view.flush();
                assertTrue(view.isStreaming());
                assertNotNull(findLabelContaining(view, "Alpha content"));

                // User selects Tab B mid-stream
                Button tabBButton = findButtonWithText(view, "Details");
                assertNotNull(tabBButton);
                tabBButton.fire();
                assertNotNull(findLabelContaining(view, "Beta content"), "Tab B should render immediately on click");
                Label betaLabel = findLabelContaining(view, "Beta content");

                // Later chunks arrive: Tab C resolves, Tab A grows, footer resolves
                String[] laterChunks = {
                        "tabC = TabItem(\"c\", \"Logs\", [TextContent(\"Gamma logs\")])\n",
                        "footer = TextContent(\"Still ",
                        "streaming footer...\")\n"
                };
                for (String chunk : laterChunks) {
                    view.push(chunk);
                    view.flush();
                    assertNotNull(findLabelContaining(view, "Beta content"),
                            "Tab B should stay selected after chunk: " + chunk);
                    assertSame(betaLabel, findLabelContaining(view, "Beta content"),
                            "Selected tab content node should be reused");
                    assertNull(findLabelContaining(view, "Gamma logs"),
                            "Auto-follow must not steal selection from user-selected tab");
                }

                // Finish stream — Tab B must remain selected
                view.finish();
                view.flush();
                assertFalse(view.isStreaming());
                assertSame(betaLabel, findLabelContaining(view, "Beta content"));
                assertNull(findLabelContaining(view, "Alpha content"));
                assertNull(findLabelContaining(view, "Gamma logs"));
            } finally {
                view.reset();
                view.flush();
                stage.close();
            }
        });
    }

    // ── 13. reset() mid-stream ───────────────────────────────────────────────

    @Test
    void resetMidStreamClearsEverythingAndAllowsFreshStream() throws Exception {
        fx(() -> {
            var registry = standardTestRegistry(null);
            var view = new OpenUIView(STD_LIBRARY, registry);
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);

            // Case A: flush mid-stream, then reset
            view.push("$k = \"dirty\"\nroot = Stack([hdr, bad])\nhdr = TextContent(\"Partial");
            view.flush();
            assertTrue(view.isStreaming());
            assertFalse(view.getChildren().isEmpty());
            assertEquals("dirty", view.getState().get("$k"));

            view.reset();
            view.flush();
            assertFalse(view.isStreaming());
            assertTrue(view.getChildren().isEmpty());
            assertTrue(view.getState().isEmpty());
            assertTrue(view.getErrors().isEmpty());
            assertEquals("", view.getText());

            // Fresh stream after reset works identically to batch
            String second = "root = Stack([ok])\nok = TextContent(\"Clean start\")\n";
            Snapshot expectedSecond = renderBatch(second, registry);
            view.push("root = Stack([ok])\n");
            view.flush();
            view.push("ok = TextContent(\"Clean start\")\n");
            view.finish();
            view.flush();
            assertEquals(expectedSecond, Snapshot.capture(view));

            // Case B: queued push followed immediately by reset before flush
            view.push("root = Stack([stale])\nstale = NoSuchComp()\n");
            view.reset();
            view.push(second);
            view.finish();
            view.flush();
            assertEquals(expectedSecond, Snapshot.capture(view));
            assertNull(findLabelContaining(view, "NoSuchComp"));

            // Case C: reset after finished stream with unknown component placeholders
            view.setText("root = Stack([NoSuchComp()])");
            view.flush();
            assertFalse(view.getErrors().isEmpty());
            assertNotNull(findLabelContaining(view, "NoSuchComp"));
            view.push("root = Stack([a])\na = TextContent(\"In progress");
            view.flush();
            view.reset();
            view.flush();
            assertFalse(view.isStreaming());
            assertTrue(view.getChildren().isEmpty());
            assertTrue(view.getErrors().isEmpty());
        });
    }

    // ── 14. Push from a background thread concurrently ───────────────────────

    @Test
    void backgroundThreadConcurrentPushMatchesBatchRender() throws Exception {
        List<Path> demos = demoFiles();
        String source = Files.readString(demos.get(0), StandardCharsets.UTF_8);

        var registry = standardTestRegistry(null);
        ToolProvider provider = (tool, args) -> CompletableFuture.completedFuture("Shift log synced");
        var batchView = fx(() -> {
            var v = new OpenUIView(STD_LIBRARY, registry);
            v.setToolProvider(provider);
            v.setText(source);
            v.flush();
            return v;
        });
        // Settle the completed Query future on the FX thread
        fx(batchView::flush);
        Snapshot expected = fx(() -> Snapshot.capture(batchView));

        var viewRef = new AtomicReference<OpenUIView>();
        var stageRef = new AtomicReference<Stage>();
        var finished = new CountDownLatch(1);
        var sawStreaming = new CountDownLatch(1);

        try {
            fx(() -> {
                var view = new OpenUIView(STD_LIBRARY, registry);
                view.setToolProvider(provider);
                view.streamingProperty().addListener((obs, was, is) -> {
                    if (is) sawStreaming.countDown();
                    if (was && !is) finished.countDown();
                });
                var stage = new Stage();
                stage.setScene(new Scene(new ScrollPane(view), 500, 320));
                stage.show();
                viewRef.set(view);
                stageRef.set(stage);
            });

            var view = viewRef.get();
            var producerError = new AtomicReference<Throwable>();
            var producer = new Thread(() -> {
                try {
                    var rng = new Random(0xB6_7EAD);
                    for (int pos = 0; pos < source.length(); ) {
                        int end = Math.min(source.length(), pos + 1 + rng.nextInt(12));
                        view.push(source.substring(pos, end));
                        pos = end;
                        if (pos % 64 < 12) Thread.sleep(1);
                    }
                    view.finish();
                } catch (Throwable t) {
                    producerError.set(t);
                }
            }, "openui-stream-producer");
            producer.start();

            // Concurrently flush on FX thread while background thread is pushing
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (producer.isAlive() && System.nanoTime() < deadline) {
                fx(view::flush);
                Thread.sleep(1);
            }
            producer.join(60_000);
            assertFalse(producer.isAlive(), "producer thread did not finish");
            assertNull(producerError.get(), () -> "producer threw: " + producerError.get());

            fx(view::flush);
            assertTrue(sawStreaming.await(60, TimeUnit.SECONDS), "never observed streaming=true");
            assertTrue(finished.await(60, TimeUnit.SECONDS), "never observed streaming=false after finish");
            // Settle the Query tool completion after finish()
            fx(view::flush);

            Snapshot actual = fx(() -> Snapshot.capture(view));
            assertEquals(expected, actual);
        } finally {
            fx(() -> {
                if (viewRef.get() != null) {
                    viewRef.get().reset();
                    viewRef.get().flush();
                }
                if (stageRef.get() != null) stageRef.get().close();
            });
        }
    }

    @Test
    void backgroundThreadResetAndRestartConcurrentlyWithFxFlushes() throws Exception {
        String first = Files.readString(demoFiles().get(1), StandardCharsets.UTF_8);
        String second = Files.readString(demoFiles().get(2), StandardCharsets.UTF_8);
        var registry = standardTestRegistry(null);
        // Query errors such as tool-not-found arrive on a later FX turn, so both views settle before comparing.
        var batch = fx(() -> {
            var v = new OpenUIView(STD_LIBRARY, registry);
            v.setText(second);
            return v;
        });
        Snapshot expectedSecond = settled(batch);

        var view = fx(() -> new OpenUIView(STD_LIBRARY, registry));
        var error = new AtomicReference<Throwable>();
        var worker = new Thread(() -> {
            try {
                // Push half of demo 2, abort with reset(), then stream demo 3 completely
                int half = first.length() / 2;
                for (int i = 0; i < half; i += 16) {
                    view.push(first.substring(i, Math.min(half, i + 16)));
                }
                view.reset();
                for (int i = 0; i < second.length(); i += 16) {
                    view.push(second.substring(i, Math.min(second.length(), i + 16)));
                }
                view.finish();
            } catch (Throwable t) {
                error.set(t);
            }
        }, "openui-reset-producer");

        worker.start();
        while (worker.isAlive()) {
            fx(view::flush);
        }
        worker.join(5_000);
        assertNull(error.get());
        assertEquals(expectedSecond, settled(view));
    }

    /** Flush, let queued FX work (asynchronous tool results) run, and repeat until nothing changes. */
    private static Snapshot settled(OpenUIView view) throws Exception {
        Snapshot last = null;
        for (int i = 0; i < 10; i++) {
            fx(view::flush);
            fx(() -> null);
            Snapshot now = fx(() -> {
                view.flush();
                return Snapshot.capture(view);
            });
            if (now.equals(last)) return now;
            last = now;
        }
        return last;
    }

    // ── 15. Edge-case hardening tests (regression tests for core streaming bugs) ─

    @Test
    void emptyPushStartsFreshStreamAndClearsPreviousMessage() throws Exception {
        fx(() -> {
            var registry = standardTestRegistry(null);
            var view = new OpenUIView(STD_LIBRARY, registry);

            // Populate an initial finished message
            view.setText("root = Stack([TextContent(\"Previous message\")])");
            view.flush();
            assertNotNull(findLabelContaining(view, "Previous message"));
            assertFalse(view.isStreaming());

            // Real OpenAI SSE streams frequently emit an initial empty delta {"content":""}.
            // Pushing "" after a finished message must start a fresh streaming session.
            view.push("");
            view.flush();
            assertTrue(view.isStreaming(), "push(\"\") must transition view into streaming mode");
            assertTrue(view.getChildren().isEmpty(), "starting a new stream via push(\"\") must clear the previous message");
            assertEquals("", view.getText());

            // Finishing that empty stream must stay cleared, matching batch setText("")
            view.finish();
            view.flush();
            assertFalse(view.isStreaming());
            assertEquals(renderBatch("", registry), Snapshot.capture(view));
        });
    }

    @Test
    void streamingPropertyListenerSeesRenderedTreeStateAndErrors() throws Exception {
        fx(() -> {
            var registry = standardTestRegistry(null);
            var view = new OpenUIView(STD_LIBRARY, registry);

            var observed = new ArrayList<String>();
            view.streamingProperty().addListener((obs, wasStreaming, isStreaming) -> {
                if (isStreaming) {
                    // When streaming transitions false -> true, the first chunk's tree must already be mounted
                    Label first = findLabelContaining(view, "Partial");
                    observed.add("start:" + (first != null ? first.getText() : "null"));
                } else {
                    // When streaming transitions true -> false, final tree, state, and diagnostics must already be visible
                    Label finalLabel = findLabelContaining(view, "Final");
                    observed.add("end:" + (finalLabel != null ? finalLabel.getText() : "null")
                            + ":state=" + view.getState().get("$k")
                            + ":errors=" + view.getErrors().size());
                }
            });

            view.push("$k = \"ready\"\nroot = Stack([t, ghost])\nt = TextContent(\"Partial");
            view.flush();
            view.push("\")\nt = TextContent(\"Final\")\nghost = UnknownComp()\n");
            view.finish();
            view.flush();

            assertEquals(List.of("start:Partial", "end:Final:state=ready:errors=1"), observed);

            // Reset mid-stream also notifies streamingProperty only after children and state are cleared
            var resetObserved = new ArrayList<String>();
            view.streamingProperty().addListener((obs, wasStreaming, isStreaming) -> {
                if (wasStreaming && !isStreaming) {
                    resetObserved.add("children=" + view.getChildren().size() + ":state=" + view.getState().size());
                }
            });
            view.push("$tmp = 1\nroot = Stack([TextContent(\"Live\")])");
            view.flush();
            view.reset();
            view.flush();
            assertEquals(List.of("children=0:state=0"), resetObserved);
        });
    }

    @Test
    void rendererExceptionDoesNotCrashStreamingOrSiblings() throws Exception {
        fx(() -> {
            var registry = standardTestRegistry(null);
            registry.register("TextCallout", new FxComponent() {
                @Override public Node create(UINode node, RenderContext ctx) {
                    throw new IllegalStateException("boom during render");
                }
                @Override public boolean update(Node existing, UINode node, RenderContext ctx) {
                    throw new IllegalStateException("boom during update");
                }
            });
            var view = new OpenUIView(STD_LIBRARY, registry);
            String source = """
                    root = Stack([a, broken, b])
                    a = TextContent("Sibling A")
                    broken = TextCallout("info", "Title", "Body")
                    b = TextContent("Sibling B")
                    """;
            for (int pos = 0; pos < source.length(); pos += 10) {
                view.push(source.substring(pos, Math.min(source.length(), pos + 10)));
                view.flush();
            }
            view.finish();
            view.flush();

            assertNotNull(findLabelContaining(view, "Sibling A"));
            assertNotNull(findLabelContaining(view, "Sibling B"));
            assertNotNull(findLabelContaining(view, "TextCallout"));
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getCode() == OpenUIErrorCode.RenderError));
        });
    }

    @Test
    void unboundFormInputPreservesUserEditsCaretAndFocusDuringStreaming() throws Exception {
        AtomicReference<Stage> stageRef = new AtomicReference<>();
        AtomicReference<OpenUIView> viewRef = new AtomicReference<>();
        AtomicReference<TextField> inputRef = new AtomicReference<>();
        try {
            fx(() -> {
                var registry = standardTestRegistry(null);
                var view = new OpenUIView(STD_LIBRARY, registry);
                var stage = new Stage();
                stage.setScene(new Scene(new ScrollPane(view), 500, 320));
                stage.show();
                stageRef.set(stage);
                viewRef.set(view);

                view.push("""
                        root = Stack([hdr, frm, tail], "column", "m")
                        frm = Form("profile", Buttons([]), [f1])
                        f1 = FormControl("City", Input("city", "City"))
                        """);
                view.flush();

                TextField tf = findFirst(view, TextField.class);
                assertNotNull(tf);
                tf.requestFocus();
                tf.setText("Kyoto");
                tf.positionCaret(3);
                inputRef.set(tf);
            });

            fx(() -> {
                var stage = stageRef.get();
                var view = viewRef.get();
                var tf = inputRef.get();
                assertSame(tf, stage.getScene().getFocusOwner());

                view.push("hdr = CardHeader(\"Travel\", \"Draft\")\n");
                view.flush();
                view.push("tail = TextContent(\"Ready\")\n");
                view.finish();
                view.flush();

                assertSame(tf, findFirst(view, TextField.class));
                assertSame(tf, stage.getScene().getFocusOwner());
                assertEquals("Kyoto", tf.getText());
                assertEquals(3, tf.getCaretPosition());
            });
        } finally {
            fx(() -> {
                if (viewRef.get() != null) {
                    viewRef.get().reset();
                    viewRef.get().flush();
                }
                if (stageRef.get() != null) stageRef.get().close();
            });
        }
    }

    // ── Helpers & realistic headless test ComponentRegistry ──────────────────

    private static String[] decodeTwoByteChunks(byte[] bytes, int split) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        CharBuffer out = CharBuffer.allocate(bytes.length + 16);

        ByteBuffer first = ByteBuffer.wrap(bytes, 0, split);
        CoderResult r1 = decoder.decode(first, out, false);
        assertFalse(r1.isError(), () -> "UTF-8 error in chunk 1 at split " + split + ": " + r1);
        out.flip();
        String part1 = out.toString();

        // Carry undecoded tail bytes (if split landed inside a multi-byte UTF-8 sequence) into chunk 2
        int remaining = first.remaining();
        ByteBuffer second = ByteBuffer.allocate(remaining + (bytes.length - split));
        second.put(first);
        second.put(bytes, split, bytes.length - split);
        second.flip();

        out.clear();
        CoderResult r2 = decoder.decode(second, out, true);
        assertFalse(r2.isError(), () -> "UTF-8 error in chunk 2 at split " + split + ": " + r2);
        decoder.flush(out);
        out.flip();
        String part2 = out.toString();

        return new String[]{part1, part2};
    }

    private static Snapshot renderBatch(String source, ComponentRegistry registry) {
        return renderBatch(source, registry, false);
    }

    private static Snapshot renderBatch(String source, ComponentRegistry registry, boolean notices) {
        var view = new OpenUIView(STD_LIBRARY, registry);
        if (notices) view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        view.setText(source);
        view.flush();
        return Snapshot.capture(view);
    }

    record Snapshot(Tree tree, List<String> errors, Map<String, Object> state, String text) {
        static Snapshot capture(OpenUIView view) {
            Tree tree = Tree.capture(view);
            List<String> errs = view.getErrors().stream()
                    .map(e -> e.getSource().getWire() + ":" + e.getCode().getWire()
                            + ":" + Objects.toString(e.getStatementId(), "")
                            + ":" + Objects.toString(e.getComponent(), ""))
                    .sorted()
                    .toList();
            return new Snapshot(tree, errs, new LinkedHashMap<>(view.getState()), view.getText());
        }
    }

    record Tree(String kind, String type, String key, String id, String text, Object props, List<Tree> children) {
        static Tree capture(Node node) {
            var tags = node.getProperties();
            String text = node instanceof Labeled label ? label.getText()
                    : node instanceof TextInputControl input ? input.getText() : null;
            // Ignore control skins so mounted and unmounted trees compare equal.
            List<Tree> children = node instanceof Parent p && !(node instanceof Control)
                    ? p.getChildrenUnmodifiable().stream().map(Tree::capture).toList() : List.of();
            return new Tree(node.getClass().getSimpleName(), (String) tags.get("test.type"),
                    (String) tags.get("test.key"), node.getId(), text, tags.get("test.summary"), children);
        }
    }

    private static final class ReuseCounters {
        final AtomicInteger creates = new AtomicInteger();
        final AtomicInteger updates = new AtomicInteger();
    }

    private static ComponentRegistry standardTestRegistry(ReuseCounters counters) {
        ComponentRegistry registry = new ComponentRegistry();

        // Register a generic recursive fallback for every standard component first
        for (String name : STD_LIBRARY.getComponentNames()) {
            registry.register(name, counted(counters, new GenericRenderer()));
        }

        // Override key interactive & structural components with realistic JavaFX controls
        registry.register("TextContent", counted(counters, new TextRenderer("text")));
        registry.register("CardHeader", counted(counters, new TwoLabelRenderer("title", "subtitle")));
        registry.register("InlineHeader", counted(counters, new TwoLabelRenderer("heading", "description")));
        registry.register("TextCallout", counted(counters, new TwoLabelRenderer("title", "description")));
        registry.register("Input", counted(counters, new InputRenderer()));
        registry.register("TextArea", counted(counters, new TextAreaRenderer()));
        registry.register("Button", counted(counters, new ButtonRenderer()));
        // Keep GenericRenderer for Tabs in equivalence checks so all tab bodies are materialized and verified;
        // interactive tab switching with streaming auto-follow is tested explicitly via TabsRenderer(true).
        registry.register("Table", counted(counters, new TableRenderer()));

        return registry;
    }

    private static FxComponent counted(ReuseCounters counters, FxComponent delegate) {
        if (counters == null) return delegate;
        return new FxComponent() {
            @Override
            public Node create(UINode node, RenderContext ctx) {
                counters.creates.incrementAndGet();
                return delegate.create(node, ctx);
            }

            @Override
            public void skipped(Node existing, UINode node) {
                counters.updates.incrementAndGet();
            }

            @Override
            public boolean update(Node existing, UINode node, RenderContext ctx) {
                boolean reused = delegate.update(existing, node, ctx);
                if (reused) counters.updates.incrementAndGet();
                return reused;
            }
        };
    }

    private static void tag(Node node, UINode ui) {
        node.getProperties().put("test.type", ui.type());
        node.getProperties().put("test.key", ui.key());
        int hash = ui.key().lastIndexOf('#');
        if (hash >= 0) node.setId(ui.key().substring(hash + 1));
    }

    private static void syncChildren(javafx.collections.ObservableList<Node> target, List<Node> desired) {
        for (int i = 0; i < desired.size(); i++) {
            Node n = desired.get(i);
            if (i < target.size() && target.get(i) == n) continue;
            target.remove(n);
            target.add(i, n);
        }
        if (target.size() > desired.size()) {
            target.remove(desired.size(), target.size());
        }
    }

    /** Keep child positions in the props, including mixed arrays and nulls. */
    static final class GenericRenderer implements FxComponent {
        record Child(String key) {}

        // Action ASTs use reference equality. Compare their wire representation across parses.
        record Action(Values.Plan plan) {
            @Override public boolean equals(Object other) {
                return other instanceof Action a && plan.value().toJson().equals(a.plan.value().toJson());
            }
            @Override public int hashCode() { return plan.value().toJson().hashCode(); }
        }

        @Override
        public Node create(UINode ui, RenderContext ctx) {
            VBox box = new VBox();
            tag(box, ui);
            update(box, ui, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            List<Node> rendered = new ArrayList<>();
            var summary = new LinkedHashMap<String, Object>();
            for (String name : ui.props().names()) {
                Object raw = ui.props().raw(name);
                if (raw != null) summary.put(name, capture(raw, ctx, rendered));
            }
            box.getProperties().put("test.summary", summary);
            syncChildren(box.getChildren(), rendered);
            return true;
        }

        private Object capture(Object value, RenderContext ctx, List<Node> rendered) {
            if (value instanceof Values.Plan plan) return new Action(plan);
            if (value instanceof UINode child) {
                rendered.add(ctx.render(child));
                return new Child(child.key());
            }
            if (value instanceof List<?> list)
                return list.stream().map(item -> capture(item, ctx, rendered)).toList();
            if (value instanceof Map<?, ?> map) {
                var fields = new LinkedHashMap<String, Object>();
                map.forEach((key, item) -> fields.put((String) key, capture(item, ctx, rendered)));
                return fields;
            }
            return value;
        }
    }

    private static final class TextRenderer implements FxComponent {
        private final String prop;
        TextRenderer(String prop) { this.prop = prop; }

        @Override
        public Node create(UINode ui, RenderContext ctx) {
            Label label = new Label();
            tag(label, ui);
            update(label, ui, ctx);
            return label;
        }

        @Override
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (!(existing instanceof Label label)) return false;
            String text = Objects.toString(ui.props().string(prop), "");
            if (!text.equals(label.getText())) label.setText(text);
            return true;
        }
    }

    private static final class TwoLabelRenderer implements FxComponent {
        private final String primary;
        private final String secondary;
        TwoLabelRenderer(String primary, String secondary) {
            this.primary = primary;
            this.secondary = secondary;
        }

        @Override
        public Node create(UINode ui, RenderContext ctx) {
            VBox box = new VBox(new Label(), new Label());
            tag(box, ui);
            update(box, ui, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (!(existing instanceof VBox box) || box.getChildren().size() != 2) return false;
            Label l1 = (Label) box.getChildren().get(0);
            Label l2 = (Label) box.getChildren().get(1);
            String t1 = Objects.toString(ui.props().string(primary), "");
            String t2 = Objects.toString(ui.props().string(secondary), "");
            if (!t1.equals(l1.getText())) l1.setText(t1);
            if (!t2.equals(l2.getText())) l2.setText(t2);
            return true;
        }
    }

    private static final class InputRenderer implements FxComponent {
        @Override
        public Node create(UINode ui, RenderContext ctx) {
            TextField tf = new TextField();
            tag(tf, ui);
            tf.textProperty().addListener((obs, old, text) -> {
                if (tf.getProperties().containsKey("syncing")) return;
                Props p = (Props) tf.getUserData();
                if (p == null) return;
                Binding b = p.binding("value");
                if (b != null) ctx.write(b, text);
                else if (p.string("name") != null) ctx.form().setValue(p.string("name"), text);
            });
            update(tf, ui, ctx);
            return tf;
        }

        @Override
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (!(existing instanceof TextField tf)) return false;
            Props p = ui.props();
            tf.setUserData(p);
            String name = p.string("name");
            if (name != null) ctx.form().registerField(name, p.raw("rules"));
            Binding b = p.binding("value");
            Object val = b != null ? ctx.read(b) : (name != null ? ctx.form().value(name) : null);
            String text = Objects.toString(val, "");
            if (!text.equals(tf.getText())) {
                tf.getProperties().put("syncing", Boolean.TRUE);
                tf.setText(text);
                tf.getProperties().remove("syncing");
            }
            return true;
        }
    }

    private static final class TextAreaRenderer implements FxComponent {
        @Override
        public Node create(UINode ui, RenderContext ctx) {
            TextArea ta = new TextArea();
            tag(ta, ui);
            ta.textProperty().addListener((obs, old, text) -> {
                if (ta.getProperties().containsKey("syncing")) return;
                Props p = (Props) ta.getUserData();
                if (p == null) return;
                Binding b = p.binding("value");
                if (b != null) ctx.write(b, text);
                else if (p.string("name") != null) ctx.form().setValue(p.string("name"), text);
            });
            update(ta, ui, ctx);
            return ta;
        }

        @Override
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (!(existing instanceof TextArea ta)) return false;
            Props p = ui.props();
            ta.setUserData(p);
            String name = p.string("name");
            if (name != null) ctx.form().registerField(name, p.raw("rules"));
            Binding b = p.binding("value");
            Object val = b != null ? ctx.read(b) : (name != null ? ctx.form().value(name) : null);
            String text = Objects.toString(val, "");
            if (!text.equals(ta.getText())) {
                ta.getProperties().put("syncing", Boolean.TRUE);
                ta.setText(text);
                ta.getProperties().remove("syncing");
            }
            return true;
        }
    }

    private static final class ButtonRenderer implements FxComponent {
        @Override
        public Node create(UINode ui, RenderContext ctx) {
            Button btn = new Button();
            tag(btn, ui);
            update(btn, ui, ctx);
            return btn;
        }

        @Override
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (!(existing instanceof Button btn)) return false;
            String label = Objects.toString(ui.props().string("label"), "");
            if (!label.equals(btn.getText())) btn.setText(label);
            btn.setDisable(ctx.isStreaming());
            btn.setOnAction(e -> ctx.dispatch(ui.props().action("action")));
            return true;
        }
    }

    /** Realistic Tabs renderer mirroring StandardComponents streaming auto-follow + user lock. */
    private static final class TabsRenderer implements FxComponent {
        private final boolean autoFollow;
        TabsRenderer(boolean autoFollow) { this.autoFollow = autoFollow; }

        private static final class State {
            String activeValue;
            boolean userInteracted;
            Map<String, Integer> prevSizes;
            final HBox bar = new HBox();
            final VBox body = new VBox();
            List<UINode> items = List.of();
            RenderContext ctx;
        }

        @Override
        public Node create(UINode ui, RenderContext ctx) {
            VBox root = new VBox();
            tag(root, ui);
            State st = new State();
            root.getChildren().addAll(st.bar, st.body);
            root.getProperties().put("tabs.state", st);
            update(root, ui, ctx);
            return root;
        }

        @Override
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (!(existing instanceof VBox root)) return false;
            State st = (State) root.getProperties().get("tabs.state");
            if (st == null) return false;
            List<UINode> items = ui.props().children("items");
            st.items = items;
            st.ctx = ctx;
            if (items.isEmpty()) {
                st.bar.getChildren().clear();
                st.body.getChildren().clear();
                return true;
            }
            if (st.activeValue == null) {
                st.activeValue = tabValue(items.get(0), 0);
            }
            if (autoFollow && !st.userInteracted) {
                Map<String, Integer> nextSizes = new HashMap<>();
                String candidate = null;
                for (int i = 0; i < items.size(); i++) {
                    String val = tabValue(items.get(i), i);
                    int size = items.get(i).props().children("content").size();
                    nextSizes.put(val, size);
                    if (st.prevSizes != null && size > st.prevSizes.getOrDefault(val, 0)) {
                        candidate = val;
                    }
                }
                if (st.prevSizes != null && ctx.isStreaming() && candidate != null) {
                    st.activeValue = candidate;
                }
                st.prevSizes = nextSizes;
            }
            boolean exists = false;
            for (int i = 0; i < items.size(); i++) {
                if (tabValue(items.get(i), i).equals(st.activeValue)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) st.activeValue = tabValue(items.get(0), 0);
            renderTabs(st);
            return true;
        }

        private static String tabValue(UINode item, int index) {
            String v = item.props().string("value");
            return v != null ? v : "tab-" + index;
        }

        private static void renderTabs(State st) {
            List<Node> triggers = new ArrayList<>(st.items.size());
            UINode active = null;
            for (int i = 0; i < st.items.size(); i++) {
                UINode item = st.items.get(i);
                String val = tabValue(item, i);
                String label = Objects.requireNonNullElse(item.props().string("trigger"), val);
                if (val.equals(st.activeValue)) active = item;
                Button btn = new Button(label);
                btn.setOnAction(e -> {
                    st.userInteracted = true;
                    st.activeValue = val;
                    renderTabs(st);
                });
                triggers.add(btn);
            }
            st.bar.getChildren().setAll(triggers);
            if (active != null && st.ctx != null) {
                List<Node> content = new ArrayList<>();
                for (UINode child : active.props().children("content")) {
                    Node n = st.ctx.render(child);
                    if (n != null) content.add(n);
                }
                syncChildren(st.body.getChildren(), content);
            } else {
                st.body.getChildren().clear();
            }
        }
    }

    /** Lightweight Table renderer that inspects all columns and rows (handles 5,000+ rows cleanly). */
    private static final class TableRenderer implements FxComponent {
        @Override
        public Node create(UINode ui, RenderContext ctx) {
            VBox box = new VBox();
            tag(box, ui);
            update(box, ui, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            List<UINode> cols = ui.props().children("columns");
            int maxRows = 0;
            StringBuilder summary = new StringBuilder();
            for (UINode col : cols) {
                String label = col.props().string("label");
                List<Object> data = col.props().list("data");
                maxRows = Math.max(maxRows, data.size());
                summary.append(label).append('(').append(data.size());
                if (!data.isEmpty()) {
                    summary.append(':').append(data.get(0)).append("..").append(data.get(data.size() - 1));
                }
                summary.append(");");
            }
            box.getProperties().put("test.rowCount", maxRows);
            box.getProperties().put("test.summary", summary.toString());
            return true;
        }
    }

    private static <T extends Node> T findFirst(Node root, Class<T> cls) {
        if (cls.isInstance(root)) return cls.cast(root);
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                T found = findFirst(child, cls);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Label findLabelContaining(Node root, String needle) {
        if (root instanceof Label l && l.getText() != null && l.getText().contains(needle)) return l;
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                Label found = findLabelContaining(child, needle);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Button findButtonWithText(Node root, String text) {
        if (root instanceof Button b && text.equals(b.getText())) return b;
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                Button found = findButtonWithText(child, text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
