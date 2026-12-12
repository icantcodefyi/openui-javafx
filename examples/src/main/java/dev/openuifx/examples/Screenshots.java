package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletableFuture;
import javafx.animation.AnimationTimer;

/**
 * Renders each bundled demo off-screen and writes PNGs, so the README images always match the code.
 * Run with {@code ./gradlew :examples:screenshots}; no window is shown.
 */
public final class Screenshots {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "docs");
        Files.createDirectories(out);
        var done = new CompletableFuture<Void>();
        Platform.startup(() -> {
            try {
                Playground app = new Playground();
                Scene scene = app.scene();
                app.restart();
                new AnimationTimer() {
                    boolean mid;

                    @Override public void handle(long now) {
                        try {
                            app.pulse(now);
                            scene.getRoot().applyCss();
                            scene.getRoot().layout();
                            app.measuredLayout();
                            if (!mid && app.fraction() >= .4) {
                                mid = true;
                                capture(app, scene, out, "stream");
                            }
                            if (app.fraction() == 1) {
                                stop();
                                Platform.runLater(() -> {
                                    try {
                                        capture(app, scene, out, "replay");
                                        app.switchMode(Playground.Mode.GALLERY);
                                        capture(app, scene, out, "gallery");
                                        app.switchMode(Playground.Mode.LIVE);
                                        capture(app, scene, out, "live");
                                        for (var demo : Playground.DEMOS)
                                            render(demo, false, out.resolve(demo.file() + ".png"));
                                        render(Playground.DEMOS.get(0), false, out.resolve("playground-light.png"));
                                        render(Playground.DEMOS.get(0), true, out.resolve("playground-dark.png"));
                                        done.complete(null);
                                    } catch (Throwable error) {
                                        done.completeExceptionally(error);
                                    }
                                });
                            }
                        } catch (Throwable error) {
                            stop();
                            done.completeExceptionally(error);
                        }
                    }
                }.start();
            } catch (Throwable error) {
                done.completeExceptionally(error);
            }
        });
        try {
            done.get();
        } finally {
            Platform.exit();
        }
    }

    private static void capture(Playground app, Scene scene, Path out, String name) throws IOException {
        for (String theme : new String[]{"light", "dark"}) {
            Path file = out.resolve("app-" + name + "-" + theme + ".png");
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            app.measuredLayout();
            ImageIO.write(toBuffered(scene.snapshot(null)), "png", file.toFile());
            System.out.println("wrote " + file);
            app.theme();
        }
    }

    private static void render(Playground.Demo demo, boolean dark, Path file) throws IOException {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setDark(dark);
        view.setToolProvider(new DemoTools());
        StackPane root = new StackPane(view);
        root.setStyle("-fx-padding: 24; -fx-background-color: " + (dark ? "#141413" : "#F3F0E8") + ";");
        Scene scene = new Scene(root, 1100, 10);
        scene.setFill(dark ? Color.web("#141413") : Color.web("#F3F0E8"));
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        view.push(demo.source());
        view.finish();
        view.flush();
        root.applyCss();
        root.layout();
        double height = Math.min(2400, root.prefHeight(1100));
        root.resize(1100, height);
        root.layout();
        WritableImage image = root.snapshot(null, new WritableImage(1100, (int) Math.ceil(height)));
        ImageIO.write(toBuffered(image), "png", file.toFile());
        System.out.println("wrote " + file + " (" + (int) height + "px)");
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
