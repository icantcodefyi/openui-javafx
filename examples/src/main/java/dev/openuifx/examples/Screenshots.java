package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.transform.Transform;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;

/**
 * Renders each bundled demo off-screen and writes PNGs, so the README images always match the code.
 * Run with {@code ./gradlew :examples:screenshots}; no window is shown.
 */
public final class Screenshots {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "docs");
        Files.createDirectories(out);
        Platform.startup(() -> {});
        try {
            if (args.length > 1 && args[1].equals("--playground")) {
                captureFlight(out, false);
                captureFlight(out, true);
                return;
            }
            for (String theme : new String[]{"light", "dark"}) {
                var finished = new CompletableFuture<Void>();
                Platform.runLater(() -> {
                    try {
                        new Capture(out, theme, finished).start();
                    } catch (Throwable t) {
                        finished.completeExceptionally(t);
                    }
                });
                finished.get();
            }
            for (var demo : Playground.DEMOS)
                render(demo, false, out.resolve(demo.file() + ".png"));
            render(Playground.DEMOS.get(0), false, out.resolve("playground-light.png"));
            render(Playground.DEMOS.get(0), true, out.resolve("playground-dark.png"));
        } finally {
            Platform.exit();
        }
    }

    private static void captureFlight(Path out, boolean dark) throws Exception {
        var replay = new FutureTask<>(() -> {
            var app = new Playground();
            var scene = app.scene(1320, 789);
            if (dark) app.theme();
            app.restart();
            scene.getRoot().lookupAll(".demo").stream().map(Button.class::cast)
                    .filter(button -> button.getText().equals("Flight booking"))
                    .findFirst().orElseThrow().fire();
            // Advance the replay clock without waiting for real-time playback.
            for (long now = 1; app.fraction() < 1; now += 50_000_000L) {
                app.pulse(now);
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                app.measuredLayout();
            }
            return scene.getRoot();
        });
        Platform.runLater(replay);
        var root = replay.get();
        // Let the itinerary query complete on the next FX turn.
        var capture = new FutureTask<>(() -> {
            root.applyCss();
            root.layout();
            var params = new SnapshotParameters();
            params.setTransform(Transform.scale(4.0 / 3, 4.0 / 3));
            return root.snapshot(params, new WritableImage(1760, 1052));
        });
        Platform.runLater(capture);
        var file = out.resolve(dark ? "playground-dark.png" : "playground-light.png");
        ImageIO.write(toBuffered(capture.get()), "png", file.toFile());
    }

    /** Drive the real transport at 1×. Keep disk encoding outside the measured replay. */
    private static final class Capture extends AnimationTimer {
        private final Playground app = new Playground();
        private final Scene scene = app.scene(Integer.getInteger("sheet.width", 1380), Integer.getInteger("sheet.height", 860));
        private final Path out;
        private final String theme;
        private final CompletableFuture<Void> finished;
        private WritableImage stream;

        Capture(Path out, String theme, CompletableFuture<Void> finished) {
            this.out = out;
            this.theme = theme;
            this.finished = finished;
            if (theme.equals("dark")) app.theme();
            app.restart();
        }

        @Override public void handle(long now) {
            try {
                boolean settled = app.fraction() == 1;
                app.pulse(now);
                layout();
                if (stream == null && app.fraction() >= .4) {
                    stream = scene.snapshot(null);
                    System.out.println(theme + " mid " + app.measurements());
                }
                if (settled) {
                    stop();
                    System.out.println(theme + " end " + app.measurements());
                    write("stream", stream);
                    write("replay", scene.snapshot(null));
                    app.switchMode(Playground.Mode.GALLERY);
                    layout();
                    write("gallery", scene.snapshot(null));
                    app.switchMode(Playground.Mode.LIVE);
                    layout();
                    write("live", scene.snapshot(null));
                    finished.complete(null);
                }
            } catch (Throwable t) {
                stop();
                finished.completeExceptionally(t);
            }
        }

        private void layout() {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            app.measuredLayout();
        }

        private void write(String name, WritableImage image) throws IOException {
            Path file = out.resolve("app-" + name + "-" + theme + ".png");
            ImageIO.write(toBuffered(image), "png", file.toFile());
        }
    }

    private static void render(Playground.Demo demo, boolean dark, Path file) throws Exception {
        var create = new FutureTask<>(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setDark(dark);
            view.setToolProvider(new DemoTools());
            view.push(demo.source());
            view.finish();
            view.flush();
            return view;
        });
        Platform.runLater(create);
        var view = create.get();
        // The tool provider posts even immediately completed queries to the next FX turn.
        var capture = new FutureTask<>(() -> snapshot(view, dark));
        Platform.runLater(capture);
        ImageIO.write(toBuffered(capture.get()), "png", file.toFile());
    }

    private static WritableImage snapshot(OpenUIView view, boolean dark) {
        view.flush();
        StackPane root = new StackPane(view);
        root.setStyle("-fx-padding: 24; -fx-background-color: " + (dark ? "#141413" : "#F3F0E8") + ";");
        Scene scene = new Scene(root, 1100, 10);
        scene.setFill(dark ? Color.web("#141413") : Color.web("#F3F0E8"));
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        root.applyCss();
        root.layout();
        double height = Math.min(2400, root.prefHeight(1100));
        root.resize(1100, height);
        root.layout();
        return root.snapshot(null, new WritableImage(1100, (int) Math.ceil(height)));
    }

    private static BufferedImage toBuffered(WritableImage image) {
        int w = (int) image.getWidth(), h = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                buffered.setRGB(x, y, reader.getArgb(x, y));
            }
        }
        return buffered;
    }
}
