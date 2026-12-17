package dev.openuifx.benchmarks;

import com.openui.lang.Library;
import com.sun.management.ThreadMXBean;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.stage.Stage;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Headless JavaFX streaming benchmark measuring parse + evaluate + reconcile latency,
 * per-flush heap allocation, node reuse ratio, and time-to-first-paint across the
 * bundled demos and a large synthetic program at chunk sizes 4, 16, and 64 chars.
 */
public final class StreamingBenchmark {
    private static final int[] CHUNK_SIZES = {4, 16, 64};
    private static final int DEMO_WARMUP_RUNS = 2;
    private static final int DEMO_MEASURED_RUNS = 5;
    private static final int LARGE_WARMUP_RUNS = 1;
    private static final int LARGE_MEASURED_RUNS = 3;

    private record ProgramCase(String name, String source, int warmupRuns, int measuredRuns) {}

    private record RunMetrics(
            int flushes,
            double p50Ms,
            double p95Ms,
            double maxMs,
            double totalMs,
            double avgAllocKb,
            double totalAllocMb,
            long creates,
            long updates,
            double ttfpMs,
            int ttfpChunk
    ) {
        double reuseRatio() {
            long total = creates + updates;
            return total == 0 ? 0.0 : (100.0 * updates) / total;
        }
    }

    static final class Counters {
        final AtomicLong creates = new AtomicLong();
        final AtomicLong updates = new AtomicLong();

        void reset() {
            creates.set(0);
            updates.set(0);
        }
    }

    public static void main(String[] args) throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(started::countDown);
        Platform.setImplicitExit(false);
        if (!started.await(15, TimeUnit.SECONDS)) {
            throw new IllegalStateException("JavaFX toolkit failed to start");
        }

        try {
            List<ProgramCase> cases = loadCases();
            Library library = StandardLibrary.load();
            Counters counters = new Counters();
            ComponentRegistry registry = wrapRegistry(StandardComponents.createRegistry(), counters);

            ThreadMXBean threadBean = ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean
                    && bean.isThreadAllocatedMemorySupported() ? (ThreadMXBean) ManagementFactory.getThreadMXBean() : null;
            if (threadBean != null && !threadBean.isThreadAllocatedMemoryEnabled()) {
                threadBean.setThreadAllocatedMemoryEnabled(true);
            }

            Map<String, Map<Integer, RunMetrics>> results = fx(() -> {
                Stage stage = new Stage();
                OpenUIView view = new OpenUIView(library, registry);
                view.setToolProvider((tool, toolArgs) -> CompletableFuture.completedFuture("ok"));
                ScrollPane root = new ScrollPane(view);
                root.setFitToWidth(true);
                Scene scene = new Scene(root, 960, 720);
                stage.setScene(scene);
                stage.show();

                try {
                    // Global JIT warmup across representative demo and synthetic shapes before timing.
                    runOnce(view, scene, cases.get(0).source, 16, counters, threadBean);
                    runOnce(view, scene, cases.get(cases.size() - 1).source, 64, counters, threadBean);

                    Map<String, Map<Integer, RunMetrics>> all = new LinkedHashMap<>();
                    for (ProgramCase pc : cases) {
                        Map<Integer, RunMetrics> byChunk = new LinkedHashMap<>();
                        for (int chunkSize : CHUNK_SIZES) {
                            for (int w = 0; w < pc.warmupRuns; w++) {
                                runOnce(view, scene, pc.source, chunkSize, counters, threadBean);
                            }
                            List<RunMetrics> runs = new ArrayList<>(pc.measuredRuns);
                            for (int r = 0; r < pc.measuredRuns; r++) {
                                runs.add(runOnce(view, scene, pc.source, chunkSize, counters, threadBean));
                            }
                            byChunk.put(chunkSize, medianRun(runs));
                        }
                        all.put(pc.name, byChunk);
                    }
                    return all;
                } finally {
                    view.reset();
                    view.flush();
                    stage.close();
                }
            });

            printReport(cases, results, threadBean != null);
        } finally {
            Platform.exit();
        }
    }

    private static RunMetrics runOnce(
            OpenUIView view,
            Scene scene,
            String source,
            int chunkSize,
            Counters counters,
            ThreadMXBean threadBean
    ) {
        view.reset();
        view.flush();
        counters.reset();

        int len = source.length();
        int chunkCount = (len + chunkSize - 1) / chunkSize;
        long[] flushNanos = new long[chunkCount + 1];
        long totalAllocBytes = 0;
        long threadId = Thread.currentThread().getId();

        long ttfpNanos = -1;
        int ttfpChunk = -1;
        long cumulativeNanos = 0;

        int idx = 0;
        for (int pos = 0; pos < len; pos += chunkSize) {
            String delta = source.substring(pos, Math.min(len, pos + chunkSize));
            long allocBefore = threadBean != null ? threadBean.getThreadAllocatedBytes(threadId) : 0;
            long start = System.nanoTime();
            view.push(delta);
            view.flush();
            if (ttfpNanos < 0 && !view.getChildren().isEmpty()) {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
            }
            long elapsed = System.nanoTime() - start;
            long allocAfter = threadBean != null ? threadBean.getThreadAllocatedBytes(threadId) : 0;

            flushNanos[idx] = elapsed;
            cumulativeNanos += elapsed;
            if (allocAfter > allocBefore) totalAllocBytes += (allocAfter - allocBefore);
            if (ttfpNanos < 0 && !view.getChildren().isEmpty()) {
                ttfpNanos = cumulativeNanos;
                ttfpChunk = idx + 1;
            }
            idx++;
        }

        // Final finish() + flush()
        long allocBefore = threadBean != null ? threadBean.getThreadAllocatedBytes(threadId) : 0;
        long start = System.nanoTime();
        view.finish();
        view.flush();
        if (ttfpNanos < 0 && !view.getChildren().isEmpty()) {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
        }
        long elapsed = System.nanoTime() - start;
        long allocAfter = threadBean != null ? threadBean.getThreadAllocatedBytes(threadId) : 0;

        flushNanos[idx] = elapsed;
        cumulativeNanos += elapsed;
        if (allocAfter > allocBefore) totalAllocBytes += (allocAfter - allocBefore);
        if (ttfpNanos < 0) {
            ttfpNanos = cumulativeNanos;
            ttfpChunk = idx + 1;
        }

        long[] sorted = Arrays.copyOf(flushNanos, flushNanos.length);
        Arrays.sort(sorted);
        double p50Ms = percentile(sorted, 0.50) / 1_000_000.0;
        double p95Ms = percentile(sorted, 0.95) / 1_000_000.0;
        double maxMs = sorted[sorted.length - 1] / 1_000_000.0;
        double totalMs = cumulativeNanos / 1_000_000.0;
        double avgAllocKb = (totalAllocBytes / (double) flushNanos.length) / 1024.0;
        double totalAllocMb = totalAllocBytes / (1024.0 * 1024.0);

        return new RunMetrics(
                flushNanos.length,
                p50Ms,
                p95Ms,
                maxMs,
                totalMs,
                avgAllocKb,
                totalAllocMb,
                counters.creates.get(),
                counters.updates.get(),
                ttfpNanos / 1_000_000.0,
                ttfpChunk
        );
    }

    private static long percentile(long[] sorted, double p) {
        if (sorted.length == 0) return 0;
        int idx = (int) Math.ceil(p * sorted.length) - 1;
        idx = Math.max(0, Math.min(sorted.length - 1, idx));
        return sorted[idx];
    }

    private static RunMetrics medianRun(List<RunMetrics> runs) {
        List<RunMetrics> ordered = new ArrayList<>(runs);
        ordered.sort((a, b) -> Double.compare(a.totalMs, b.totalMs));
        return ordered.get(ordered.size() / 2);
    }

    static ComponentRegistry wrapRegistry(ComponentRegistry base, Counters counters) {
        ComponentRegistry wrapped = new ComponentRegistry();
        for (var entry : base.all().entrySet()) {
            FxComponent delegate = entry.getValue();
            wrapped.register(entry.getKey(), new FxComponent() {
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
            });
        }
        return wrapped;
    }

    private static List<ProgramCase> loadCases() throws IOException {
        Path demosDir = resolveDemosDir();
        List<ProgramCase> cases = new ArrayList<>();
        try (var stream = Files.list(demosDir)) {
            List<Path> files = stream
                    .filter(p -> p.getFileName().toString().endsWith(".openui"))
                    .sorted()
                    .toList();
            for (Path f : files) {
                String name = f.getFileName().toString().replace(".openui", "");
                String source = Files.readString(f, StandardCharsets.UTF_8);
                cases.add(new ProgramCase(name, source, DEMO_WARMUP_RUNS, DEMO_MEASURED_RUNS));
            }
        }
        cases.add(new ProgramCase("synthetic-large", syntheticProgram(200), LARGE_WARMUP_RUNS, LARGE_MEASURED_RUNS));
        return cases;
    }

    // Fourteen fixed statements plus three per card and up to two extra notes.
    static String syntheticProgram(int statements) {
        int cards = (statements - 14) / 3;
        int notes = (statements - 14) % 3;
        StringBuilder sb = new StringBuilder();
        sb.append("root = Stack([hdr, trend, tbl");
        for (int i = 0; i < cards; i++) {
            sb.append(", c").append(i);
        }
        for (int i = 0; i < notes; i++) sb.append(", note").append(i);
        sb.append(", frm], \"column\", \"m\")\n");
        sb.append("hdr = CardHeader(\"Fleet telemetry\", \"" + statements + " statements / 100-row table / " + cards + " service cards\")\n");
        sb.append("trend = LineChart([\"00\",\"02\",\"04\",\"06\",\"08\",\"10\",\"12\",\"14\",\"16\",\"18\",\"20\",\"22\"], [s1, s2], \"linear\", \"Hour\", \"p99 ms\", 210)\n");
        sb.append("s1 = Series(\"US East\", [91, 95, 102, 118, 134, 149, 141, 128, 122, 115, 108, 99])\n");
        sb.append("s2 = Series(\"EU West\", [104, 111, 119, 142, 188, 212, 195, 171, 156, 139, 124, 112])\n");

        // 100-row Table
        int rows = 100;
        StringBuilder colSvc = new StringBuilder();
        StringBuilder colLat = new StringBuilder();
        StringBuilder colErr = new StringBuilder();
        StringBuilder colReg = new StringBuilder();
        for (int r = 0; r < rows; r++) {
            if (r > 0) {
                colSvc.append(',');
                colLat.append(',');
                colErr.append(',');
                colReg.append(',');
            }
            colSvc.append("\"svc-").append(r).append('"');
            colLat.append(15 + (r * 7) % 180);
            colErr.append(String.format(Locale.ROOT, "%.2f", (r % 15) * 0.05));
            colReg.append(r % 2 == 0 ? "\"us-east-1\"" : "\"eu-west-1\"");
        }
        sb.append("tbl = Table([tc1, tc2, tc3, tc4])\n");
        sb.append("tc1 = Col(\"Service\", [").append(colSvc).append("])\n");
        sb.append("tc2 = Col(\"p99 (ms)\", [").append(colLat).append("], \"number\")\n");
        sb.append("tc3 = Col(\"Error %\", [").append(colErr).append("], \"number\")\n");
        sb.append("tc4 = Col(\"Region\", [").append(colReg).append("])\n");

        for (int i = 0; i < cards; i++) {
            sb.append("c").append(i).append(" = Card([ch").append(i).append(", ct").append(i).append("])\n");
            sb.append("ch").append(i).append(" = InlineHeader(\"Cluster ").append(i)
                    .append("\", \"Region ").append(i % 2 == 0 ? "US-East" : "EU-West").append("\")\n");
            sb.append("ct").append(i).append(" = TextContent(\"Throughput ").append(1200 + i * 37)
                    .append(" req/s, p99 ").append(42 + (i * 5) % 90).append(" ms.\")\n");
        }

        for (int i = 0; i < notes; i++) {
            sb.append("note").append(i).append(" = TextContent(\"Metrics averaged over five minutes.\")\n");
        }
        sb.append("$summary = \"All clusters nominal\"\n");
        sb.append("frm = Card([Form(\"ops\", btns, [fld])])\n");
        sb.append("fld = FormControl(\"Shift note\", Input(\"note\", \"Enter note\", \"text\", {required: true}, $summary))\n");
        sb.append("btns = Buttons([Button(\"Acknowledge\", @ToAssistant(\"Ack\"))])\n");
        return sb.toString();
    }

    static Path resolveDemosDir() {
        String prop = System.getProperty("benchmarks.demosDir");
        if (prop != null && !prop.isBlank()) {
            Path p = Path.of(prop);
            if (Files.isDirectory(p)) return p;
        }
        Path fromSub = Path.of("../examples/src/main/resources/dev/openuifx/examples/demos");
        if (Files.isDirectory(fromSub)) return fromSub.toAbsolutePath().normalize();
        Path fromRoot = Path.of("examples/src/main/resources/dev/openuifx/examples/demos");
        if (Files.isDirectory(fromRoot)) return fromRoot.toAbsolutePath().normalize();
        throw new IllegalStateException("Cannot locate demos directory");
    }

    private static void printReport(
            List<ProgramCase> cases,
            Map<String, Map<Integer, RunMetrics>> results,
            boolean hasAlloc
    ) {
        System.out.println("# OPENUI/FX Streaming Benchmark");
        System.out.println();
        System.out.printf(Locale.ROOT,
                "- JVM: %s (%s)%n- OS: %s %s (%s), %d cores%n- JavaFX: %s (Monocle headless sw)%n- Allocation tracking: %s%n%n",
                System.getProperty("java.version"),
                System.getProperty("java.vm.name"),
                System.getProperty("os.name"),
                System.getProperty("os.version"),
                System.getProperty("os.arch"),
                Runtime.getRuntime().availableProcessors(),
                System.getProperty("javafx.runtime.version", "21.0.6"),
                hasAlloc ? "ThreadMXBean.getThreadAllocatedBytes (FX thread)" : "unavailable"
        );

        System.out.println("| Program | Chars | Chunk | Flushes | p50 (ms) | p95 (ms) | Max (ms) | Total (ms) | Alloc/flush (KB) | Total alloc (MB) | Node reuse | Creates / Updates | TTFP (ms @ chunk) |");
        System.out.println("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |");
        for (ProgramCase pc : cases) {
            Map<Integer, RunMetrics> byChunk = results.get(pc.name);
            for (int chunkSize : CHUNK_SIZES) {
                RunMetrics m = byChunk.get(chunkSize);
                System.out.printf(Locale.ROOT,
                        "| `%s` | %d | %d | %d | %.3f | %.3f | %.3f | %.2f | %.1f | %.2f | %.1f%% | %d / %d | %.3f (@ %d) |%n",
                        pc.name,
                        pc.source.length(),
                        chunkSize,
                        m.flushes,
                        m.p50Ms,
                        m.p95Ms,
                        m.maxMs,
                        m.totalMs,
                        m.avgAllocKb,
                        m.totalAllocMb,
                        m.reuseRatio(),
                        m.creates,
                        m.updates,
                        m.ttfpMs,
                        m.ttfpChunk
                );
            }
        }
        System.out.println();
    }

    private static <T> T fx(java.util.concurrent.Callable<T> task) throws Exception {
        FutureTask<T> future = new FutureTask<>(task);
        Platform.runLater(future);
        return future.get(180, TimeUnit.SECONDS);
    }
}
