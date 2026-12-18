package dev.openuifx.benchmarks;

import com.sun.management.ThreadMXBean;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;

import static dev.openuifx.benchmarks.StreamingBenchmark.*;

public final class FrameBenchmark {
    private static final int RUNS = 3;
    private final Counters counters = new Counters();
    private final OpenUIView view = new OpenUIView(StandardLibrary.load(),
            wrapRegistry(StandardComponents.createRegistry(), counters));
    private final ScrollPane root = new ScrollPane(view);
    private final Scene scene = new Scene(root, 960, 720);
    private final WritableImage image = new WritableImage(960, 720);
    private final ThreadMXBean bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);

    public static void main(String[] args) throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            var task = new FutureTask<Void>(() -> {
                new FrameBenchmark().run(args);
                return null;
            });
            Platform.runLater(task);
            task.get();
        } finally {
            Platform.exit();
        }
    }

    private void run(String[] args) throws IOException, InterruptedException {
        if (bean == null || !bean.isThreadAllocatedMemorySupported())
            throw new IllegalStateException("Use a JDK with ThreadMXBean allocation counters");
        bean.setThreadAllocatedMemoryEnabled(true);
        System.out.printf("%s %s %s, %d processors, %s %s, JavaFX %s%n",
                System.getProperty("os.name"), System.getProperty("os.version"), System.getProperty("os.arch"),
                Runtime.getRuntime().availableProcessors(), System.getProperty("java.vm.name"),
                System.getProperty("java.runtime.version"), System.getProperty("javafx.runtime.version"));
        if (System.getProperty("os.name").startsWith("Mac"))
            new ProcessBuilder("sysctl", "machdep.cpu.brand_string", "hw.memsize").inheritIO().start().waitFor();

        view.setToolProvider((tool, params) -> CompletableFuture.completedFuture("ok"));
        root.setFitToWidth(true);
        var stage = new Stage();
        stage.setScene(scene);
        stage.show();
        try (var paths = Files.list(resolveDemosDir())) {
            if (Arrays.equals(args, new String[]{"--unfinished"})) {
                unfinished();
                return;
            }
            if (args.length > 0 && args[0].equals("--long-list")) {
                longList(args.length > 1 ? Integer.parseInt(args[1]) : 2000);
                return;
            }
            if (Arrays.equals(args, new String[]{"--heap"})) {
                measureHeap();
                return;
            }
            if (args.length > 0 && args[0].equals("--table-chart")) {
                tableChart(args.length > 1 ? Integer.parseInt(args[1]) : 400,
                        args.length > 2 ? Integer.parseInt(args[2]) : 8);
                return;
            }
            if (args.length > 0 && args[0].equals("--per-char")) {
                perCharacter(args.length > 1 ? Integer.parseInt(args[1]) : 400);
                return;
            }
            System.out.println("Milliseconds per push (p50 / p95 / max), one warmup then " + RUNS + " pooled streams");
            System.out.println("| Program | Chars | Chunk | Pushes | Core | CSS + layout | Ready | Snapshot | Total | KiB/push | Reuse |");
            System.out.println("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |");
            if (args.length > 0) {
                for (String arg : args) measureFleet(Integer.parseInt(arg));
                return;
            }
            for (var path : paths.filter(p -> p.toString().endsWith(".openui")).sorted().toList()) {
                measure(path.getFileName().toString().replace(".openui", ""), Files.readString(path), 16, false);
            }
            // Keep roughly 200 frames per synthetic stream as the answer grows.
            for (int n : new int[]{200, 500, 900, 2000}) measureFleet(n);
            // Long scrolling answer following the streaming tail (most content offscreen above).
            measure("fleet-2000-bottom", syntheticProgram(2000), 512, true);
        } finally {
            stage.close();
        }
    }

    private void unfinished() {
        root.setContent(null);
        scene.setRoot(view);
        String prefix = "root = Stack([" + "TextContent(\"x\"),".repeat(5000) + "TextContent(\"";
        long[] samples = new long[100];
        for (int i = -1; i < samples.length; i++) {
            long start = System.nanoTime();
            view.push(i < 0 ? prefix : "a");
            view.flush();
            view.applyCss();
            view.layout();
            long elapsed = System.nanoTime() - start;
            if (i < 0) System.out.printf("First render %.2f ms%n", elapsed / 1e6);
            else samples[i] = elapsed;
        }
        Arrays.sort(samples);
        System.out.printf("Large unfinished expression, 100 single-character updates including CSS/layout, "
                + "p50 %.2f ms, p95 %.2f ms, max %.2f ms%n",
                samples[49] / 1e6, samples[94] / 1e6, samples[99] / 1e6);
    }

    /** A Stack that repeats a card over {@code items} objects with {@code @Each}. */
    static String eachCardProgram(int items) {
        var sb = new StringBuilder("root = Stack(@Each(items, \"it\", Card([CardHeader(it.t), TextContent(it.b)])))\nitems = [");
        for (int i = 0; i < items; i++) {
            sb.append(i == 0 ? "" : ", ").append("{t: \"Item ").append(i).append("\", b: \"Body text for item ")
                    .append(i).append(", with a sentence of detail.\"}");
        }
        return sb.append("]\n").toString();
    }

    /**
     * Sets a long {@code @Each} card list in one call, in a scroll pane and directly in the scene, and
     * reports each phase of the first frame. Then streams it in 512-character pushes and reports per push.
     */
    private void longList(int items) {
        String source = eachCardProgram(items);
        System.out.printf(Locale.ROOT, "@Each over %d objects into Card([CardHeader, TextContent]), %d characters%n",
                items, source.length());
        System.out.println("| Host | Run | setText + flush | CSS | Layout | Ready | Snapshot |");
        System.out.println("| --- | ---: | ---: | ---: | ---: | ---: | ---: |");
        for (boolean scroll : new boolean[]{true, false}) {
            if (scroll) {
                scene.setRoot(root);
                root.setContent(view);
            } else {
                root.setContent(null);
                scene.setRoot(view);
            }
            javafx.scene.Parent host = scene.getRoot();
            for (int run = -2; run < RUNS; run++) {
                view.reset();
                view.flush();
                if (scroll) root.setVvalue(0);
                host.applyCss();
                host.layout();
                long start = System.nanoTime();
                view.setText(source);
                view.flush();
                long flushed = System.nanoTime();
                host.applyCss();
                long styled = System.nanoTime();
                host.layout();
                long laidOut = System.nanoTime();
                scene.snapshot(image);
                long end = System.nanoTime();
                if (!view.getErrors().isEmpty()) throw new AssertionError(view.getErrors());
                if (run < 0) continue;
                System.out.printf(Locale.ROOT, "| %s | %d | %.1f | %.1f | %.1f | %.1f | %.1f |%n",
                        scroll ? "ScrollPane" : "Scene", run + 1, (flushed - start) / 1e6, (styled - flushed) / 1e6,
                        (laidOut - styled) / 1e6, (laidOut - start) / 1e6, (end - laidOut) / 1e6);
            }
        }
        scene.setRoot(root);
        root.setContent(view);
        int chunk = 512;
        int pushes = (source.length() + chunk - 1) / chunk;
        long[] ready = new long[pushes * RUNS];
        for (int run = -1; run < RUNS; run++) {
            view.reset();
            view.flush();
            root.setVvalue(0);
            for (int i = 0; i < pushes; i++) {
                long start = System.nanoTime();
                view.push(source.substring(i * chunk, Math.min(source.length(), (i + 1) * chunk)));
                view.flush();
                root.applyCss();
                root.layout();
                if (run >= 0) ready[run * pushes + i] = System.nanoTime() - start;
            }
            view.finish();
            view.flush();
            if (!view.getErrors().isEmpty() || !source.equals(view.getText())) throw new AssertionError(view.getErrors());
        }
        System.out.printf(Locale.ROOT, "Streamed in a scroll pane, %d pushes of %d characters, ready ms p50 / p95 / max: %s%n",
                pushes, chunk, stats(ready));
    }

    /**
     * {@code root} first, then a Table and a BarChart that both pluck columns from one literal of
     * {@code rows} objects, which streams last as a single growing statement.
     */
    static String tableChartProgram(int rows) {
        var sb = new StringBuilder("""
                root = Stack([Card([CardHeader("Orders", "Revenue by order"), orders]), Card([sales])])
                orders = Table([Col("Order", rows.id), Col("Region", rows.region), \
                Col("Units", rows.units, "number"), Col("Revenue", rows.revenue, "number")])
                sales = BarChart(rows.id, [Series("Revenue", rows.revenue)])
                rows = [""");
        String[] regions = {"US-East", "US-West", "EU-West", "EU-North", "AP-South"};
        for (int i = 0; i < rows; i++) {
            sb.append(i == 0 ? "" : ", ").append(String.format(Locale.ROOT,
                    "{id: \"A-%04d\", region: \"%s\", units: %d, revenue: %d}",
                    i + 1, regions[i % regions.length], 3 + (i * 7) % 40, 1200 + (i * 373) % 9000));
        }
        return sb.append("]\n").toString();
    }

    /** Nodes under {@code node}, itself included. */
    static int nodeCount(javafx.scene.Node node) {
        int n = 1;
        if (node instanceof javafx.scene.Parent p) {
            for (var child : p.getChildrenUnmodifiable()) n += nodeCount(child);
        }
        return n;
    }

    /**
     * Streams {@link #tableChartProgram} in {@code chunk}-character pushes into the scroll pane, with
     * the forced {@code applyCss()} and {@code layout()} after each flush, and reports wall time per
     * push for the flush, CSS + layout, and both together, then FX-thread CPU time for both together,
     * which other processes on the machine disturb less. The last column counts the view's nodes.
     */
    private void tableChart(int rows, int chunk) {
        String source = tableChartProgram(rows);
        int pushes = (source.length() + chunk - 1) / chunk;
        System.out.printf(Locale.ROOT, "Table + BarChart over %d rows, %d characters, %d pushes of %d%n",
                rows, source.length(), pushes, chunk);
        System.out.println("Milliseconds per push (p50 / p95 / max)");
        System.out.println("| Run | Flush | CSS + layout | Ready | Ready CPU | Ready over 16.7 ms | Nodes |");
        System.out.println("| --- | ---: | ---: | ---: | ---: | ---: | ---: |");
        long[][] all = new long[4][pushes * RUNS];
        for (int run = -1; run < RUNS; run++) {
            view.reset();
            view.flush();
            root.setVvalue(0);
            root.applyCss();
            root.layout();
            long[][] samples = new long[4][pushes];
            for (int i = 0; i < pushes; i++) {
                long cpu = bean.getCurrentThreadCpuTime();
                long start = System.nanoTime();
                view.push(source.substring(i * chunk, Math.min(source.length(), (i + 1) * chunk)));
                view.flush();
                long flushed = System.nanoTime();
                root.applyCss();
                root.layout();
                long end = System.nanoTime();
                samples[3][i] = bean.getCurrentThreadCpuTime() - cpu;
                samples[0][i] = flushed - start;
                samples[1][i] = end - flushed;
                samples[2][i] = end - start;
            }
            view.finish();
            view.flush();
            root.applyCss();
            root.layout();
            if (!view.getErrors().isEmpty() || !source.equals(view.getText())) throw new AssertionError(view.getErrors());
            if (run < 0) continue;
            for (int k = 0; k < 4; k++) System.arraycopy(samples[k], 0, all[k], run * pushes, pushes);
            long over = Arrays.stream(samples[2]).filter(t -> t > 16_700_000L).count();
            System.out.printf(Locale.ROOT, "| %d | %s | %s | %s | %s | %d | %d |%n", run + 1, stats(samples[0]),
                    stats(samples[1]), stats(samples[2]), stats(samples[3]), over, nodeCount(view));
        }
        long over = Arrays.stream(all[2]).filter(t -> t > 16_700_000L).count();
        System.out.printf(Locale.ROOT, "| All | %s | %s | %s | %s | %d | |%n", stats(all[0]), stats(all[1]),
                stats(all[2]), stats(all[3]), over);
    }

    /** A stack of {@code cards} card statements, about 97 characters each. */
    static String cardProgram(int cards) {
        var sb = new StringBuilder("root = Stack([");
        for (int i = 0; i < cards; i++) sb.append(i == 0 ? "" : ", ").append("c").append(i);
        sb.append("])\n");
        for (int i = 0; i < cards; i++) {
            sb.append("c").append(i).append(" = Card([CardHeader(\"Cluster ").append(i).append("\", \"Region ")
                    .append(i % 2 == 0 ? "US-East" : "EU-West").append("\"), TextContent(\"Throughput ")
                    .append(1200 + i * 37).append(" req/s, p99 ").append(42 + (i * 5) % 90).append(" ms.\")])\n");
        }
        return sb.toString();
    }

    /**
     * Pushes a card document one character at a time with a flush after each, and reports the
     * push-and-flush time per quarter of the stream. Constant per-push cost gives four equal quarters.
     */
    private void perCharacter(int cards) {
        String source = cardProgram(cards);
        System.out.printf(Locale.ROOT, "%d cards, %d characters, one push and flush per character%n",
                cards, source.length());
        System.out.println("| Run | Q1 ms | Q2 ms | Q3 ms | Q4 ms | Q4 / Q1 | Finish ms |");
        System.out.println("| --- | ---: | ---: | ---: | ---: | ---: | ---: |");
        for (int run = -1; run < RUNS; run++) {
            view.reset();
            view.flush();
            long[] quarters = new long[4];
            for (int i = 0; i < source.length(); i++) {
                long start = System.nanoTime();
                view.push(source.substring(i, i + 1));
                view.flush();
                quarters[(int) ((long) i * 4 / source.length())] += System.nanoTime() - start;
            }
            long start = System.nanoTime();
            view.finish();
            view.flush();
            long finish = System.nanoTime() - start;
            if (!view.getErrors().isEmpty() || !source.equals(view.getText())) throw new AssertionError(view.getErrors());
            if (run < 0) continue;
            System.out.printf(Locale.ROOT, "| %d | %.0f | %.0f | %.0f | %.0f | %.2f | %.1f |%n", run + 1,
                    quarters[0] / 1e6, quarters[1] / 1e6, quarters[2] / 1e6, quarters[3] / 1e6,
                    (double) quarters[3] / quarters[0], finish / 1e6);
        }
    }

    private void measureFleet(int n) {
        int chunk = switch (n) {
            case 200 -> 64;
            case 500 -> 128;
            case 900 -> 256;
            case 2000 -> 512;
            case 5000 -> 1024;
            default -> throw new IllegalArgumentException("Unsupported fleet size " + n);
        };
        String source = syntheticProgram(n);
        if (source.lines().count() != n) throw new AssertionError("Wrong statement count");
        measure("fleet-" + n, source, chunk, false);
    }

    // Isolate a single document. The timing loop also retains queued FX work from prior streams.
    private void measureHeap() {
        scene.snapshot(image);
        long empty = liveHeap();
        String source = syntheticProgram(2000);
        for (int i = 0; i < source.length(); i += 512) {
            view.push(source.substring(i, Math.min(source.length(), i + 512)));
            view.flush();
            root.applyCss();
            root.layout();
            scene.snapshot(image);
        }
        view.finish();
        view.flush();
        scene.snapshot(image);
        if (!view.hasContent() || !view.getErrors().isEmpty()) throw new AssertionError(view.getErrors());
        long loaded = liveHeap();
        System.out.printf(Locale.ROOT, "Post-GC JVM heap (MiB): empty %.2f, fleet-2000 %.2f, delta %.2f%n",
                empty / 1048576.0, loaded / 1048576.0, (loaded - empty) / 1048576.0);
    }

    private static long liveHeap() {
        System.gc();
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private void measure(String name, String source, int chunk, boolean followBottom) {
        int pushes = (source.length() + chunk - 1) / chunk;
        long[] core = new long[pushes * RUNS];
        long[] layout = new long[core.length];
        long[] ready = new long[core.length];
        long[] snapshot = new long[core.length];
        long[] total = new long[core.length];
        long[] firstContent = new long[RUNS];
        long bytes = 0;
        for (int run = -1; run < RUNS; run++) {
            view.reset();
            view.flush();
            root.setVvalue(followBottom ? 1.0 : 0.0);
            scene.snapshot(image);
            if (run == 0) counters.reset();
            long streamStart = System.nanoTime();
            for (int i = 0; i < pushes; i++) {
                String delta = source.substring(i * chunk, Math.min(source.length(), (i + 1) * chunk));
                long allocated = bean.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                view.push(delta);
                view.flush();
                if (followBottom) root.setVvalue(1.0);
                long flushed = System.nanoTime();
                root.applyCss();
                root.layout();
                long laidOut = System.nanoTime();
                scene.snapshot(image);
                long end = System.nanoTime();
                if (run < 0) continue;
                if (firstContent[run] == 0 && view.hasContent()) firstContent[run] = end - streamStart;
                bytes += bean.getCurrentThreadAllocatedBytes() - allocated;
                int index = run * pushes + i;
                core[index] = flushed - start;
                layout[index] = laidOut - flushed;
                ready[index] = laidOut - start;
                snapshot[index] = end - laidOut;
                total[index] = end - start;
            }
            if (view.getChildren().isEmpty() || !source.equals(view.getText()))
                throw new AssertionError("Incomplete stream for " + name);
        }
        long updates = counters.updates.get();
        System.out.printf(Locale.ROOT, "| %s | %d | %d | %d | %s | %s | %s | %s | %s | %.1f | %.2f%% |%n",
                name, source.length(), chunk, core.length, stats(core), stats(layout), stats(ready), stats(snapshot),
                stats(total), bytes / 1024.0 / core.length, 100.0 * updates / (updates + counters.creates.get()));
        if (Arrays.stream(firstContent).allMatch(t -> t > 0))
            System.out.println(name + " first content snapshot (ms): " + stats(firstContent));
        view.finish();
        view.flush();
        if (!view.getErrors().isEmpty()) throw new AssertionError(name + " diagnostics " + view.getErrors());
    }

    private static String stats(long[] nanos) {
        Arrays.sort(nanos);
        return String.format(Locale.ROOT, "%.3f / %.3f / %.3f", nanos[(nanos.length - 1) / 2] / 1e6,
                nanos[(int) Math.ceil(nanos.length * .95) - 1] / 1e6, nanos[nanos.length - 1] / 1e6);
    }
}
