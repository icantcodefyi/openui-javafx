package dev.openuifx.examples;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIValues;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ViewportVBox;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A model reply as it streamed, and the checks a streamed reply must pass in a view: no
 * exception or render error in any frame, content that never disappears once shown, controls
 * that keep their instances, typed text that survives the rest of the stream, and a finished
 * view equal to a one-shot render of the whole text. The live test records replies; the
 * recorded ones replay offline with the model's own chunking.
 */
final class ModelStream {
    /** One SSE content delta and when it arrived, in milliseconds after the request was sent. */
    record Chunk(long ms, String text) {}

    /** A reply: what was asked, the conversation before it, and the deltas in order. */
    record Recording(String name, String model, String recordedAt, String prompt,
                     List<OpenAICompatibleSseClient.Message> history, List<Chunk> chunks) {
        String text() {
            var sb = new StringBuilder();
            chunks.forEach(c -> sb.append(c.text()));
            return sb.toString();
        }

        String json() {
            var sb = new StringBuilder("{\n");
            sb.append("  \"name\": ").append(str(name)).append(",\n");
            sb.append("  \"model\": ").append(str(model)).append(",\n");
            sb.append("  \"recordedAt\": ").append(str(recordedAt)).append(",\n");
            sb.append("  \"prompt\": ").append(str(prompt)).append(",\n");
            sb.append("  \"history\": [");
            for (int i = 0; i < history.size(); i++) {
                var m = history.get(i);
                sb.append(i == 0 ? "\n" : ",\n").append("    {\"role\": ").append(str(m.role()))
                        .append(", \"content\": ").append(str(m.content())).append('}');
            }
            sb.append(history.isEmpty() ? "],\n" : "\n  ],\n");
            sb.append("  \"chunks\": [");
            for (int i = 0; i < chunks.size(); i++) {
                var c = chunks.get(i);
                sb.append(i == 0 ? "\n" : ",\n").append("    {\"ms\": ").append(c.ms())
                        .append(", \"text\": ").append(str(c.text())).append('}');
            }
            return sb.append(chunks.isEmpty() ? "]\n}\n" : "\n  ]\n}\n").toString();
        }

        @SuppressWarnings("unchecked")
        static Recording parse(String json) {
            var map = (Map<String, Object>) OpenUIValues.toJava(OpenUIValues.fromJson(json));
            var history = new ArrayList<OpenAICompatibleSseClient.Message>();
            for (Object o : (List<Object>) map.get("history")) {
                var m = (Map<String, Object>) o;
                history.add(new OpenAICompatibleSseClient.Message((String) m.get("role"), (String) m.get("content")));
            }
            var chunks = new ArrayList<Chunk>();
            for (Object o : (List<Object>) map.get("chunks")) {
                var c = (Map<String, Object>) o;
                chunks.add(new Chunk(((Number) c.get("ms")).longValue(), (String) c.get("text")));
            }
            return new Recording((String) map.get("name"), (String) map.get("model"), (String) map.get("recordedAt"),
                    (String) map.get("prompt"), history, chunks);
        }
    }

    /** The models whose replies are recorded under {@code src/test/resources/dev/openuifx/examples/live}. */
    static final List<String> MODELS = List.of("claude-sonnet-5-5", "claude-haiku-5-5");
    /** The replies recorded for each model. */
    static final List<String> NAMES = List.of("form", "table", "chart", "cards", "follow-up-1", "follow-up-2",
            "controls", "dashboard", "faq", "itinerary", "long");
    /** Every recorded reply as {@code model/name}. */
    static final List<String> RECORDED = MODELS.stream().flatMap(m -> NAMES.stream().map(n -> m + "/" + n)).toList();

    static Recording recorded(String name) {
        try (InputStream in = ModelStream.class.getResourceAsStream("live/" + name + ".json")) {
            return Recording.parse(new String(Objects.requireNonNull(in, name).readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void save(Path dir, Recording r) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(r.name() + ".json"), r.json());
    }

    /** What one replay measured. Times are in milliseconds. */
    record Report(String name, int frames, int chars, int controls, int identityChecks,
                  double firstContentMs, double firstControlMs, double[] renderMs, String typed, List<String> streamingErrors) {
        double percentile(double p) {
            if (renderMs.length == 0) return 0;
            double[] sorted = renderMs.clone();
            Arrays.sort(sorted);
            return sorted[Math.min(sorted.length - 1, (int) Math.ceil(p * sorted.length) - 1)];
        }

        private static String ms(double value) {
            return value < 0 ? "none" : String.format(Locale.ROOT, "%.0f ms", value);
        }

        String line() {
            return String.format(Locale.ROOT, "%-30s %4d frames %6d chars %3d controls %5d identity checks  "
                            + "first content %s  first control %s  render p50 %.2f ms p95 %.2f ms max %.2f ms%s",
                    name, frames, chars, controls, identityChecks, ms(firstContentMs), ms(firstControlMs),
                    percentile(0.5), percentile(0.95), percentile(1.0), typed == null ? "" : "  typed " + typed);
        }
    }

    /**
     * Streams into a view, one frame per chunk, the way {@link LiveLog#drain} does: the raw text
     * goes through {@link Fences#clean} and only the new part is pushed. Runs on the JavaFX thread.
     */
    static final class Replay {
        private final String name;
        private final boolean type;
        private final Stage stage = new Stage();
        final OpenUIView view = StandardComponents.createView();
        private final StringBuilder raw = new StringBuilder();
        private String shown = "";
        private final List<Double> renders = new ArrayList<>();
        private final List<Throwable> thrown = new ArrayList<>();
        private final List<String> streamingErrors = new ArrayList<>();
        /** Each control, by a key from its label, with the instance last seen under that key. */
        private final Map<String, Control> controls = new HashMap<>();
        private final Map<Control, String> keys = new IdentityHashMap<>();
        private int identityChecks;
        private int frames;
        private boolean shownContent;
        private double firstControlMs = -1;
        private double firstContentMs = -1;
        private TextInputControl typedInto;
        private String typed;
        private int typedAtFrame = -1;
        private final Thread.UncaughtExceptionHandler previous;
        private final Stage batchStage = new Stage();
        private OpenUIView batch;
        private String full;
        private List<Control> ordered = List.of();
        private Set<Control> lastFrame = Set.of();

        Replay(String name, boolean type) {
            this.name = name;
            this.type = type;
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
            var scroll = new ScrollPane(view);
            scroll.setFitToWidth(true);
            stage.setScene(new Scene(scroll, 1100, 900));
            stage.show();
            // JavaFX reports exceptions from layout, CSS and listeners here instead of throwing them.
            previous = Thread.currentThread().getUncaughtExceptionHandler();
            Thread.currentThread().setUncaughtExceptionHandler((t, e) -> thrown.add(e));
        }

        /** Applies one delta and checks the frame. {@code sinceStartMs} is when it arrived. */
        void chunk(String delta, double sinceStartMs) {
            raw.append(delta);
            String next = Fences.clean(raw.toString(), false);
            long start = System.nanoTime();
            if (next.length() > shown.length()) view.push(next.substring(shown.length()));
            view.flush();
            layout(view);
            renders.add((System.nanoTime() - start) / 1e6);
            shown = next;
            frames++;
            check("frame " + frames);
            if (firstControlMs < 0 && !keys.isEmpty()) firstControlMs = sinceStartMs;
            if (firstContentMs < 0 && view.hasContent()) firstContentMs = sinceStartMs;
            if (type) typeOnce();
        }

        /**
         * Ends the stream and renders the whole text at once beside it. Compare them with
         * {@link #report} on a later turn of the JavaFX thread: a long column measures new
         * offscreen rows hidden for one pass and shows them again on the next turn.
         */
        void end() {
            full = Fences.clean(raw.toString(), true);
            if (full.length() > shown.length()) view.push(full.substring(shown.length()));
            view.finish();
            view.flush();
            layout(view);
            check("finish");
            if (typedInto == null) batch = oneShot(full, batchStage);
        }

        /** Checks the finished view against the one-shot render and closes both stages. */
        Report report() {
            try {
                layout(view);
                check("settled");
                assertTrue(thrown.isEmpty(), name + ": " + thrown);
                assertEquals(List.of(), view.getErrors(), name + " errors");
                assertEquals(List.of(), view.getUnresolvedReferences(), name + " unresolved");
                assertFalse(view.isIncomplete(), name + " incomplete");
                assertTrue(view.hasContent(), name + " shows content");
                if (typedInto != null) {
                    assertSame(typedInto, controls.get(keys.get(typedInto)), name + ": the typed field was replaced");
                    assertTrue(typedInto.getText().contains(typed), name + ": typed text kept, got " + typedInto.getText());
                    // The scene's focus owner, not isFocused: that also needs the OS to focus the window.
                    assertSame(typedInto, typedInto.getScene().getFocusOwner(), name + ": the typed field kept focus");
                } else {
                    layout(batch);
                    var expected = visibleText(batch);
                    var actual = visibleText(view);
                    if (!expected.equals(actual)) fail(name + ": finished stream differs from a one-shot render " + diff(expected, actual));
                }
                double[] ms = renders.stream().mapToDouble(Double::doubleValue).toArray();
                return new Report(name, frames, full.length(), keys.size(), identityChecks, firstContentMs, firstControlMs, ms,
                        typedInto == null ? null : typed, List.copyOf(streamingErrors));
            } finally {
                close();
            }
        }

        /** Lays both views out once more so the work they left for the next turn runs. */
        void settle() {
            layout(view);
            if (batch != null) layout(batch);
        }

        void close() {
            Thread.currentThread().setUncaughtExceptionHandler(previous);
            stage.close();
            batchStage.close();
        }

        private void check(String where) {
            String at = name + " " + where;
            assertTrue(thrown.isEmpty(), at + ": " + thrown);
            for (OpenUIError e : view.isStreaming() ? view.getStreamingErrors() : view.getErrors()) {
                assertNotEquals(OpenUIErrorCode.RenderError, e.getCode(), at + ": " + e);
                if (!streamingErrors.contains(e.toString()) && view.isStreaming()) streamingErrors.add(e.toString());
            }
            // Once something is on screen it stays on screen until the reply ends.
            if (shownContent) assertTrue(view.hasContent() && !view.getChildren().isEmpty(), at + ": content vanished");
            shownContent |= view.hasContent();
            var seen = new LinkedHashMap<String, Control>();
            collectControls(view, "", seen, new HashMap<>());
            ordered = List.copyOf(seen.values());
            var present = Collections.newSetFromMap(new IdentityHashMap<Control, Boolean>());
            present.addAll(seen.values());
            for (var e : seen.entrySet()) {
                Control before = controls.get(e.getKey());
                if (before == e.getValue()) {
                    identityChecks++;
                } else if (before != null && lastFrame.contains(before) && !present.contains(before)) {
                    // A control on screen in the last frame left it as a new one took its place.
                    fail(at + ": " + e.getKey() + " was rebuilt");
                }
                controls.put(e.getKey(), e.getValue());
                keys.put(e.getValue(), e.getKey());
            }
            lastFrame = present;
        }

        /** Types into the first text field once it shows, with real key events, while the reply still streams. */
        private void typeOnce() {
            if (typedInto != null) {
                if (frames == typedAtFrame + 3) {
                    // A few frames later the user selects part of the text and types over it.
                    typedInto.selectRange(typedInto.getLength() - 2, typedInto.getLength());
                    key(typedInto, "z");
                    typed = typed.substring(0, typed.length() - 2) + "z";
                }
                return;
            }
            for (var control : ordered) {
                if (control instanceof TextInputControl input && input.isEditable() && !input.isDisabled()) {
                    typedInto = input;
                    typedAtFrame = frames;
                    input.requestFocus();
                    typed = "Ada Lovelace";
                    for (char c : typed.toCharArray()) key(input, String.valueOf(c));
                    assertEquals(typed, input.getText().substring(input.getText().length() - typed.length()));
                    return;
                }
            }
        }

        private static void key(Node target, String character) {
            fire(target, KeyEvent.KEY_PRESSED, "", KeyCode.UNDEFINED);
            fire(target, KeyEvent.KEY_TYPED, character, KeyCode.UNDEFINED);
            fire(target, KeyEvent.KEY_RELEASED, "", KeyCode.UNDEFINED);
        }

        private static void fire(Node target, EventType<KeyEvent> type, String character, KeyCode code) {
            target.fireEvent(new KeyEvent(type, character, "", code, false, false, false, false));
        }
    }

    /** Ends a replay from a test thread: end, two more turns of the JavaFX thread, then the report. */
    static Report finish(Replay replay) throws Exception {
        try {
            LiveModelStreamTest.onFx(() -> { replay.end(); return null; });
            for (int i = 0; i < 2; i++) LiveModelStreamTest.onFx(() -> { replay.settle(); return null; });
        } catch (Exception | AssertionError e) {
            LiveModelStreamTest.onFx(() -> { replay.close(); return null; });
            throw e;
        }
        return LiveModelStreamTest.onFx(replay::report);
    }

    /** Renders {@code text} at once in {@code stage}, shown at the size the stream used. */
    static OpenUIView oneShot(String text, Stage stage) {
        var view = StandardComponents.createView();
        view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
        var scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        stage.setScene(new Scene(scroll, 1100, 900));
        stage.show();
        view.setText(text);
        view.finish();
        view.flush();
        layout(view);
        return view;
    }

    /** CSS and layout from the scene's root, as a pulse does, so the scroll pane sizes the view too. */
    static void layout(OpenUIView view) {
        var root = view.getScene().getRoot();
        root.applyCss();
        root.layout();
    }

    /**
     * Each control under a key from what labels it: its form label, accessible text, button text
     * or prompt, numbered when the same key repeats, inside a tab scoped by the tab shown. A label
     * still streaming gives a key that changes, so only controls whose key holds from one frame to
     * the next are compared.
     */
    private static void collectControls(Node node, String scope, Map<String, Control> out, Map<String, Integer> counts) {
        if (node instanceof Control control && interactive(control)) {
            String label = labelOf(control);
            if (label != null && !label.isBlank()) {
                String key = scope + control.getClass().getSimpleName() + ":" + label;
                int n = counts.merge(key, 1, Integer::sum);
                out.put(n == 1 ? key : key + "#" + n, control);
            }
        }
        // Tabs show one tab's content, and follow the tab that is streaming: scope keys by the tab shown.
        if (node.getStyleClass().contains("openui-tabs")) {
            var active = node.lookup(".openui-tab-trigger-active");
            scope = scope + "tab[" + (active instanceof Labeled l ? l.getText() : "") + "]/";
        }
        List<Node> children = node instanceof ViewportVBox column ? column.getLogicalChildren()
                : node instanceof Parent parent ? parent.getChildrenUnmodifiable() : List.of();
        for (Node child : children) collectControls(child, scope, out, counts);
    }

    private static boolean interactive(Control c) {
        return c instanceof TextInputControl || c instanceof ButtonBase
                || c instanceof javafx.scene.control.ComboBoxBase<?> || c instanceof javafx.scene.control.ChoiceBox<?>
                || c instanceof javafx.scene.control.Slider || c instanceof javafx.scene.control.Spinner<?>;
    }

    private static String labelOf(Control c) {
        Object formLabel = c.getProperties().get(dev.openuifx.components.support.AccessibilitySupport.FORM_LABEL);
        if (formLabel instanceof Labeled l) return l.getText();
        if (formLabel instanceof Text t) return t.getText();
        if (formLabel != null) return formLabel.toString();
        if (c.getAccessibleText() != null) return c.getAccessibleText();
        if (c instanceof Labeled l && !l.getText().isEmpty()) return l.getText();
        if (c instanceof TextInputControl t) return t.getPromptText();
        return null;
    }

    /** Visible and accessible text in scene order, as {@code StreamingFidelityTest} compares it. */
    static List<String> visibleText(Node root) {
        var out = new ArrayList<String>();
        collectText(root, out);
        return out;
    }

    private static void collectText(Node node, List<String> out) {
        if (!node.isVisible()) return;
        // JavaFX's own data-point symbols: on Windows it labels them a pulse later for a chart
        // built while streaming. The chart's own description above lists the same values.
        boolean symbol = node.getStyleClass().stream().anyMatch(c -> c.startsWith("chart-") && c.endsWith("-symbol"));
        if (node.getAccessibleText() != null && !symbol) out.add("a11y:" + node.getAccessibleText());
        if (node instanceof Labeled labeled) {
            if (!labeled.getText().isEmpty()) out.add(labeled.getText());
            if (labeled.getGraphic() != null) collectText(labeled.getGraphic(), out);
            return;
        }
        if (node instanceof TextInputControl input) {
            out.add("input:" + input.getText());
            return;
        }
        if (node instanceof Text text) {
            if (!text.getText().isEmpty()) out.add(text.getText());
            return;
        }
        List<Node> children = node instanceof ViewportVBox column ? column.getLogicalChildren()
                : node instanceof Parent parent ? parent.getChildrenUnmodifiable() : List.of();
        for (Node child : children) collectText(child, out);
    }

    /** Where two text lists first differ, with a little context on each side. */
    static String diff(List<String> expected, List<String> actual) {
        int i = 0;
        while (i < expected.size() && i < actual.size() && expected.get(i).equals(actual.get(i))) i++;
        int from = Math.max(0, i - 2);
        return "at " + i + " of " + expected.size() + "/" + actual.size()
                + "\n  one-shot: " + expected.subList(from, Math.min(expected.size(), i + 4))
                + "\n  streamed: " + actual.subList(from, Math.min(actual.size(), i + 4));
    }

    private static String str(String s) {
        var out = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }

    private ModelStream() {}
}
