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
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;

/**
 * Retained Java heap per rendered view. Each program is mounted in {@value #COPIES} separate
 * views inside one shown scene, styled, laid out and drawn once. The increase in used heap
 * after a full GC, divided by the number of views, is the cost of one view. Shared classes,
 * the catalog, fonts and stylesheets are loaded by a warmup pass first and are not counted.
 */
public final class MemoryBenchmark {
    private static final int COPIES = 10;
    private final Library library = StandardLibrary.load();
    private final ComponentRegistry registry = StandardComponents.createRegistry();
    private final VBox host = new VBox();
    private final Scene scene = new Scene(new ScrollPane(host), 960, 720);
    private final WritableImage image = new WritableImage(960, 720);

    public static void main(String[] args) throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            var task = new FutureTask<Void>(() -> {
                new MemoryBenchmark().run();
                return null;
            });
            Platform.runLater(task);
            task.get();
        } finally {
            Platform.exit();
        }
    }

    private void run() throws Exception {
        System.out.printf("%s %s %s, %s %s, JavaFX %s%n", System.getProperty("os.name"), System.getProperty("os.version"),
                System.getProperty("os.arch"), System.getProperty("java.vm.name"),
                System.getProperty("java.runtime.version"), System.getProperty("javafx.runtime.version"));
        var programs = new LinkedHashMap<String, String>();
        programs.put("empty view", "");
        try (var paths = Files.list(StreamingBenchmark.resolveDemosDir())) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".openui")).sorted().toList())
                programs.put(path.getFileName().toString().replace(".openui", ""), Files.readString(path));
        }
        programs.put("fleet-200", StreamingBenchmark.syntheticProgram(200));
        var stage = new Stage();
        stage.setScene(scene);
        stage.show();
        try {
            for (String source : programs.values()) mount(source, 1);
            host.getChildren().clear();
            System.out.println("Retained Java heap per view after GC, " + COPIES + " views per program");
            System.out.println("| Program | Chars | KiB per view |");
            System.out.println("| --- | ---: | ---: |");
            for (Map.Entry<String, String> program : programs.entrySet()) {
                long before = liveHeap();
                var views = mount(program.getValue(), COPIES);
                long after = liveHeap();
                System.out.printf(Locale.ROOT, "| %s | %d | %.1f |%n", program.getKey(), program.getValue().length(),
                        (after - before) / 1024.0 / COPIES);
                if (views.size() != COPIES) throw new AssertionError();
                host.getChildren().clear();
            }
        } finally {
            stage.close();
        }
    }

    private List<OpenUIView> mount(String source, int copies) {
        var views = new ArrayList<OpenUIView>(copies);
        for (int i = 0; i < copies; i++) {
            var view = new OpenUIView(library, registry);
            view.setToolProvider((tool, args) -> CompletableFuture.completedFuture("ok"));
            if (!source.isEmpty()) view.setText(source);
            host.getChildren().add(view);
            view.flush();
            if (!source.isEmpty() && !view.hasContent()) throw new AssertionError("No content");
            views.add(view);
        }
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scene.snapshot(image);
        return views;
    }

    private static long liveHeap() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(50);
        }
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }
}
