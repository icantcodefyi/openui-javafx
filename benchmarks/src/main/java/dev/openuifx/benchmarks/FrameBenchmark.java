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
            System.out.println("Milliseconds per push (p50 / p95 / max), one warmup then " + RUNS + " pooled streams");
            System.out.println("| Program | Chars | Chunk | Pushes | Core | CSS + layout | Ready | Snapshot | Total | KiB/push | Reuse |");
            System.out.println("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |");
            if (args.length > 0) {
                for (String arg : args) {
                    int n = Integer.parseInt(arg);
                    int chunk = switch (n) {
                        case 200 -> 64;
                        case 500 -> 128;
                        case 900 -> 256;
                        case 2000 -> 512;
                        case 5000 -> 1024;
                        default -> throw new IllegalArgumentException(arg);
                    };
                    measure("fleet-" + n, syntheticProgram(n), chunk, false);
                }
                System.gc();
                System.out.printf(Locale.ROOT, "Live JVM heap after final document: %.2f MiB%n",
                        ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / 1048576.0);
                return;
            }
            for (var path : paths.filter(p -> p.toString().endsWith(".openui")).sorted().toList()) {
                measure(path.getFileName().toString().replace(".openui", ""), Files.readString(path), 16, false);
            }
            // Keep roughly 200 frames per synthetic stream as the answer grows.
            int chunk = 64;
            for (int n : new int[]{200, 500, 900, 2000}) {
                String source = syntheticProgram(n);
                if (source.lines().count() != n) throw new AssertionError("Wrong statement count");
                measure("fleet-" + n, source, chunk, false);
                chunk *= 2;
            }
            // Long scrolling answer following the streaming tail (most content offscreen above).
            measure("fleet-2000-bottom", syntheticProgram(2000), 512, true);
        } finally {
            stage.close();
        }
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
