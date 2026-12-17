package dev.openuifx.benchmarks;

import com.openui.lang.Library;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;

/**
 * Time from JVM start to the first software-rendered frame of a demo. The parent process
 * starts fresh JVMs with its own classpath and options and reports the median of each phase.
 * The frame applies CSS, lays out and takes a synchronous {@code Scene.snapshot}, which draws
 * with Prism software rendering, as in {@link FrameBenchmark}.
 */
public final class ColdStartBenchmark {
    private static final String CHILD = "--child";
    private static final String[] PHASES = {"JVM to main", "Toolkit", "Library", "Registry", "View",
            "Parse + mount", "CSS", "Layout", "Paint", "Total"};

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals(CHILD)) {
            child(args[1]);
            return;
        }
        int runs = args.length > 0 ? Integer.parseInt(args[0]) : 7;
        String demo = args.length > 1 ? args[1] : "01-ops-dashboard";
        System.out.printf("%s %s %s, %d processors, %s %s%n", System.getProperty("os.name"),
                System.getProperty("os.version"), System.getProperty("os.arch"),
                Runtime.getRuntime().availableProcessors(), System.getProperty("java.vm.name"),
                System.getProperty("java.runtime.version"));
        long[][] samples = new long[PHASES.length][runs];
        for (int run = 0; run < runs; run++) {
            long[] phases = fork(demo);
            for (int p = 0; p < PHASES.length; p++) samples[p][run] = phases[p];
        }
        System.out.println("Cold start of " + demo + ", median of " + runs + " fresh JVMs (ms)");
        System.out.println("| " + String.join(" | ", PHASES) + " |");
        System.out.println("|" + " ---: |".repeat(PHASES.length));
        var row = new StringBuilder("|");
        for (long[] phase : samples) {
            Arrays.sort(phase);
            row.append(String.format(Locale.ROOT, " %.1f |", phase[runs / 2] / 1e6));
        }
        System.out.println(row);
        var totals = samples[PHASES.length - 1];
        System.out.printf(Locale.ROOT, "Total min %.1f, max %.1f ms%n", totals[0] / 1e6, totals[runs - 1] / 1e6);
    }

    private static long[] fork(String demo) throws Exception {
        var command = new ArrayList<String>();
        command.add(ProcessHandle.current().info().command().orElseThrow());
        for (String option : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            // Keep heap, module and Monocle options, but never attach a debugger or recorder twice.
            if (!option.startsWith("-agentlib") && !option.startsWith("-XX:StartFlightRecording")) command.add(option);
        }
        command.addAll(List.of("-cp", System.getProperty("java.class.path"), ColdStartBenchmark.class.getName(), CHILD, demo));
        var process = new ProcessBuilder(command).redirectErrorStream(true).start();
        long[] phases = null;
        var output = new StringBuilder();
        try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.startsWith("phases ")) phases = Arrays.stream(line.substring(7).split(" ")).mapToLong(Long::parseLong).toArray();
                else output.append(line).append('\n');
            }
        }
        if (process.waitFor() != 0 || phases == null) throw new IllegalStateException("Child JVM failed:\n" + output);
        return phases;
    }

    private static void child(String demo) throws Exception {
        long mainNanos = System.nanoTime();
        // Process start has millisecond resolution. Express it on the nanoTime clock once.
        long startNanos = mainNanos - (System.currentTimeMillis()
                - ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli()) * 1_000_000L;
        var started = new CompletableFuture<Long>();
        Platform.startup(() -> started.complete(System.nanoTime()));
        long toolkit = started.get();
        var task = new FutureTask<long[]>(() -> {
            String source = Files.readString(StreamingBenchmark.resolveDemosDir().resolve(demo + ".openui"));
            long begin = System.nanoTime();
            Library library = StandardLibrary.load();
            long loaded = System.nanoTime();
            ComponentRegistry registry = StandardComponents.createRegistry();
            long registered = System.nanoTime();
            var view = new OpenUIView(library, registry);
            var root = new ScrollPane(view);
            root.setFitToWidth(true);
            var stage = new Stage();
            stage.setScene(new Scene(root, 960, 720));
            stage.show();
            long shown = System.nanoTime();
            view.setText(source);
            view.flush();
            long mounted = System.nanoTime();
            root.applyCss();
            long styled = System.nanoTime();
            root.layout();
            long laidOut = System.nanoTime();
            stage.getScene().snapshot(new WritableImage(960, 720));
            long painted = System.nanoTime();
            if (!view.hasContent()) throw new AssertionError("No content for " + demo);
            stage.close();
            return new long[]{loaded - begin, registered - loaded, shown - registered, mounted - shown,
                    styled - mounted, laidOut - styled, painted - laidOut, painted};
        });
        Platform.runLater(task);
        long[] fx = task.get();
        Platform.exit();
        long[] phases = {mainNanos - startNanos, toolkit - mainNanos, fx[0], fx[1], fx[2], fx[3], fx[4], fx[5], fx[6],
                fx[7] - startNanos};
        System.out.println("phases " + String.join(" ", Arrays.stream(phases).mapToObj(Long::toString).toList()));
    }
}
