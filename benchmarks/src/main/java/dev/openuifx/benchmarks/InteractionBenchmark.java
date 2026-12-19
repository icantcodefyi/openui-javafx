package dev.openuifx.benchmarks;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class InteractionBenchmark {
    private static boolean HOLD;
    private final OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
    private final Stage stage = new Stage();
    private final Robot robot = new Robot();
    private Map<Control, Double> previous = Map.of();
    private double movement;
    private long start;
    private boolean probing;
    private String first;

    @SuppressWarnings("deprecation") // Keep covering the legacy pending-slot option.
    private InteractionBenchmark() {
        view.setToolProvider((name, params) -> CompletableFuture.completedFuture("ok"));
        // --args=--hold measures the opt-in held child slots; the default follows spec §4 rule 5.
        if (HOLD) view.setHoldPendingSlots(true);
        stage.setScene(new Scene(view, 960, 1800));
        stage.show();
        stage.requestFocus();
    }

    private void visit(Node node, Map<Control, Double> positions) {
        if (!node.isVisible() || node.getOpacity() == 0) return;
        if (node instanceof Control control) {
            var bounds = control.localToScene(control.getLayoutBounds());
            var scene = stage.getScene();
            if (bounds.intersects(0, 0, scene.getWidth(), scene.getHeight())) {
                double y = bounds.getMinY();
                positions.put(control, y);
                movement += Math.abs(previous.getOrDefault(control, y) - y);
                if (!probing && control.isFocusTraversable() && !control.isDisabled()) {
                    control.requestFocus();
                    if (control.isFocused()) {
                        probing = true;
                        control.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                            if (event.getCode() == KeyCode.SHIFT && first == null && control.isFocused())
                                first = String.format(Locale.ROOT, "%.1f ms %s",
                                        (System.nanoTime() - start) / 1e6, control.getClass().getSimpleName());
                        });
                        robot.keyPress(KeyCode.SHIFT);
                        robot.keyRelease(KeyCode.SHIFT);
                    }
                }
            }
        }
        if (node instanceof Parent parent)
            for (Node child : parent.getChildrenUnmodifiable()) visit(child, positions);
    }

    private void frame(String delta) {
        if (delta == null) view.finish();
        else view.push(delta);
        view.flush();
        view.applyCss();
        view.layout();
        var positions = new IdentityHashMap<Control, Double>();
        visit(view, positions);
        previous = positions;
    }

    private static <T> T fx(java.util.concurrent.Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get();
    }

    public static void main(String[] args) throws Exception {
        HOLD = java.util.Arrays.asList(args).contains("--hold");
        Platform.startup(() -> Platform.setImplicitExit(false));
        try (var files = Files.list(StreamingBenchmark.resolveDemosDir())) {
            for (var path : files.filter(p -> p.toString().endsWith(".openui")).sorted().toList()) {
                var source = Files.readString(path);
                var run = fx(InteractionBenchmark::new);
                long start = System.nanoTime();
                for (int i = 0; i < source.length(); i += 4) {
                    String chunk = source.substring(i, Math.min(i + 4, source.length()));
                    TimeUnit.NANOSECONDS.sleep(start + i / 4 * 25_000_000L - System.nanoTime());
                    fx(() -> {
                        if (run.start == 0) run.start = System.nanoTime();
                        run.frame(chunk);
                        return null;
                    });
                }
                fx(() -> { run.frame(null); return null; });
                fx(() -> {
                    System.out.printf(Locale.ROOT, "%s %s %.1f px%n", path.getFileName(), run.first, run.movement);
                    run.stage.close();
                    return null;
                });
            }
        } finally {
            Platform.exit();
        }
    }
}
