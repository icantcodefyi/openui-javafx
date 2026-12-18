package dev.openuifx.benchmarks;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.TextInputControl;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;

/**
 * Two latency measurements on the JavaFX thread, headless, each step timed through flush, CSS and
 * layout (no painting):
 * <ul>
 *   <li>Streaming: each demo pushed in small chunks as fast as the thread allows. It reports the
 *       time from the first push to the first frame with a visible control and to the first frame
 *       with a focusable one, and the per-chunk p50 and p95.</li>
 *   <li>Edits: a form of 20 inputs, each bound to its own {@code $vN}, with 20 readers. It times a
 *       keystroke into one field and a host {@code setState} of one variable. {@code EditLocalityTest}
 *       in the examples counts the components each change runs.</li>
 * </ul>
 * Run {@code ./gradlew -q :benchmarks:latency}, or add {@code --args="8"} for another chunk size.
 */
public final class LatencyBenchmark {
    private static final int WARMUP_STREAMS = 30;
    private static final int MEASURED_STREAMS = 30;
    private static final int FIELDS = 20;
    private static final int WARMUP_EDITS = 2_000;
    private static final int MEASURED_EDITS = 2_000;

    private LatencyBenchmark() {}

    public static void main(String[] args) throws Exception {
        int chunk = args.length > 0 ? Integer.parseInt(args[0]) : 4;
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            System.out.printf(Locale.ROOT, "Java %s, %s %s, %d-character chunks, %d warmup and %d measured streams per demo%n",
                    System.getProperty("java.version"), System.getProperty("os.name"), System.getProperty("os.arch"),
                    chunk, WARMUP_STREAMS, MEASURED_STREAMS);
            System.out.println("demo | chunks | first control: chunk, ms cold / warm | first focusable: chunk, ms cold / warm | chunk p50 / p95 / max ms");
            try (var files = Files.list(StreamingBenchmark.resolveDemosDir())) {
                for (Path path : files.filter(p -> p.toString().endsWith(".openui")).sorted().toList())
                    stream(path.getFileName().toString().replace(".openui", ""), Files.readString(path, StandardCharsets.UTF_8), chunk);
            }
            edits();
        } finally {
            Platform.exit();
        }
    }

    /** What one stream of one demo measured. */
    private record Stream(double firstControl, double firstFocusable, int controlChunk, int focusableChunk, double[] chunks) {}

    private static void stream(String name, String source, int chunk) throws Exception {
        Stream cold = fx(() -> streamOnce(source, chunk));
        for (int i = 0; i < WARMUP_STREAMS; i++) fx(() -> streamOnce(source, chunk));
        var firstControl = new double[MEASURED_STREAMS];
        var firstFocusable = new double[MEASURED_STREAMS];
        var chunks = new ArrayList<Double>();
        for (int i = 0; i < MEASURED_STREAMS; i++) {
            Stream run = fx(() -> streamOnce(source, chunk));
            firstControl[i] = run.firstControl;
            firstFocusable[i] = run.firstFocusable;
            for (double ms : run.chunks) chunks.add(ms);
        }
        double[] all = chunks.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        System.out.printf(Locale.ROOT, "%s | %d | %d, %.2f / %.2f | %d, %.2f / %.2f | %.3f / %.3f / %.3f%n",
                name, cold.chunks.length, cold.controlChunk, cold.firstControl, median(firstControl),
                cold.focusableChunk, cold.firstFocusable, median(firstFocusable),
                percentile(all, 50), percentile(all, 95), all[all.length - 1]);
    }

    /** One stream into a fresh view; times are milliseconds on the FX thread. */
    private static Stream streamOnce(String source, int chunk) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setToolProvider((tool, params) -> CompletableFuture.completedFuture("ok"));
        var scene = new Scene(view, 960, 1800);
        int pushes = (source.length() + chunk - 1) / chunk;
        var chunks = new double[pushes + 1];
        double firstControl = Double.NaN, firstFocusable = Double.NaN;
        int controlChunk = -1, focusableChunk = -1;
        long start = System.nanoTime();
        for (int i = 0; i <= pushes; i++) {
            long t0 = System.nanoTime();
            if (i < pushes) view.push(source.substring(i * chunk, Math.min(source.length(), (i + 1) * chunk)));
            else view.finish();
            view.flush();
            view.applyCss();
            view.layout();
            long t1 = System.nanoTime();
            chunks[i] = (t1 - t0) / 1e6;
            if (Double.isNaN(firstFocusable)) {
                int found = find(view, scene);
                // Measured to the end of the frame that first shows it, before the probe's own walk.
                if (found >= 1 && Double.isNaN(firstControl)) {
                    firstControl = (t1 - start) / 1e6;
                    controlChunk = i + 1;
                }
                if (found == 2) {
                    firstFocusable = (t1 - start) / 1e6;
                    focusableChunk = i + 1;
                }
            }
        }
        return new Stream(firstControl, firstFocusable, controlChunk, focusableChunk, chunks);
    }

    /** 2 when a visible focusable control is in the scene, 1 for any visible control, else 0. */
    private static int find(Node node, Scene scene) {
        if (!node.isVisible() || node.getOpacity() == 0) return 0;
        int best = 0;
        if (node instanceof Control control) {
            Bounds b = control.localToScene(control.getLayoutBounds());
            if (b.getWidth() > 0 && b.getHeight() > 0 && b.intersects(0, 0, scene.getWidth(), scene.getHeight()))
                best = control.isFocusTraversable() && !control.isDisabled() ? 2 : 1;
            if (best == 2) return 2;
        }
        if (node instanceof Parent parent)
            for (Node child : parent.getChildrenUnmodifiable()) {
                best = Math.max(best, find(child, scene));
                if (best == 2) return 2;
            }
        return best;
    }

    /** The same program as {@code EditLocalityTest}. */
    static String form(int fields) {
        var out = new StringBuilder("root = Stack([form, readers])\n");
        var controls = new ArrayList<String>();
        var readers = new ArrayList<String>();
        for (int i = 1; i <= fields; i++) {
            controls.add("FormControl(\"Field " + i + "\", Input(\"f" + i + "\", \"Value " + i + "\", \"text\", {}, $v" + i + "))");
            readers.add("r" + i);
        }
        out.append("form = Form(\"order\", Buttons([Button(\"Send\")]), [").append(String.join(", ", controls)).append("])\n");
        out.append("readers = Stack([").append(String.join(", ", readers)).append("])\n");
        for (int i = 1; i <= fields; i++) out.append("r").append(i).append(" = TextContent(\"Field ").append(i).append(": \" + $v").append(i).append(")\n");
        for (int i = 1; i <= fields; i++) out.append("$v").append(i).append(" = \"value ").append(i).append("\"\n");
        return out.toString();
    }

    private static void edits() throws Exception {
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view, 800, 2400);
            view.setText(form(FIELDS));
            settle(view);
            var inputs = view.lookupAll(".openui-input").stream().map(TextInputControl.class::cast).toList();
            if (inputs.size() != FIELDS) throw new IllegalStateException(inputs.size() + " inputs");
            double[] typed = new double[MEASURED_EDITS], written = new double[MEASURED_EDITS];
            for (int i = 0; i < WARMUP_EDITS + MEASURED_EDITS; i++) {
                var input = inputs.get(i % FIELDS);
                long t0 = System.nanoTime();
                // Type a character, then delete it, so the texts stay short.
                if (input.getLength() > 12) input.deleteText(12, input.getLength());
                input.appendText("x");
                settle(view);
                long t1 = System.nanoTime();
                view.setState(Map.of("$v" + (1 + (i + 7) % FIELDS), "host " + i));
                settle(view);
                long t2 = System.nanoTime();
                if (i >= WARMUP_EDITS) {
                    typed[i - WARMUP_EDITS] = (t1 - t0) / 1e6;
                    written[i - WARMUP_EDITS] = (t2 - t1) / 1e6;
                }
            }
            Arrays.sort(typed);
            Arrays.sort(written);
            System.out.printf(Locale.ROOT, "%d-field form, %d warmup then %d measured edits, ms p50 / p95 / max%n",
                    FIELDS, WARMUP_EDITS, MEASURED_EDITS);
            System.out.printf(Locale.ROOT, "keystroke into one field | %.3f / %.3f / %.3f%n",
                    percentile(typed, 50), percentile(typed, 95), typed[typed.length - 1]);
            System.out.printf(Locale.ROOT, "host setState of one variable | %.3f / %.3f / %.3f%n",
                    percentile(written, 50), percentile(written, 95), written[written.length - 1]);
            return null;
        });
    }

    private static void settle(OpenUIView view) {
        view.flush();
        view.applyCss();
        view.layout();
    }

    /** Nearest-rank percentile of sorted values. */
    private static double percentile(double[] sorted, int p) {
        int rank = (int) Math.ceil(p / 100.0 * sorted.length);
        return sorted[Math.max(0, rank - 1)];
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        return percentile(sorted, 50);
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get();
    }
}
