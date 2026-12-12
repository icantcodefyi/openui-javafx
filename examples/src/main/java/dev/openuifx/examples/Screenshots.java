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
import java.util.concurrent.FutureTask;

/**
 * Renders each bundled demo off-screen and writes PNGs, so the README images always match the code.
 * Run with {@code ./gradlew :examples:screenshots}; no window is shown.
 */
public final class Screenshots {
    private static final String[] DEMOS = {
            "01-ops-dashboard", "02-flight-booking", "03-trip-itinerary",
            "04-analytics-report", "05-settings-panel", "06-product-catalog"
    };

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "docs");
        Files.createDirectories(out);
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(started::countDown);
        started.await();
        FutureTask<Void> task = new FutureTask<>(() -> {
                for (boolean dark : new boolean[]{false, true}) {
                    capture(out, "stream", Playground.Mode.REPLAY, dark, 0.4);
                    capture(out, "replay", Playground.Mode.REPLAY, dark, 1);
                    capture(out, "gallery", Playground.Mode.GALLERY, dark, 1);
                    capture(out, "live", Playground.Mode.LIVE, dark, 1);
                }
                for (String demo : DEMOS) {
                    render(demo, false, out.resolve(demo + ".png"));
                }
                render("01-ops-dashboard", false, out.resolve("playground-light.png"));
                render("01-ops-dashboard", true, out.resolve("playground-dark.png"));
                return null;
        });
        Platform.runLater(task);
        try {
            task.get();
        } finally {
            Platform.exit();
        }
    }

    private static void capture(Path out, String name, Playground.Mode mode, boolean dark, double progress)
            throws IOException {
        Playground app = new Playground();
        Scene scene = app.scene();
        app.snapshot(mode, dark, progress);
        Path file = out.resolve("app-" + name + (dark ? "-dark" : "-light") + ".png");
        ImageIO.write(toBuffered(scene.snapshot(null)), "png", file.toFile());
        System.out.println("wrote " + file);
    }

    private static void render(String demo, boolean dark, Path file) throws IOException {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setDark(dark);
        view.setToolProvider(new DemoTools());
        StackPane root = new StackPane(view);
        root.setStyle("-fx-padding: 24; -fx-background-color: " + (dark ? "#0f1115" : "#f6f7f9") + ";");
        Scene scene = new Scene(root, 1100, 10);
        scene.setFill(dark ? Color.web("#0f1115") : Color.web("#f6f7f9"));
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        view.push(load(demo));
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

    private static String load(String demo) throws IOException {
        try (InputStream in = Screenshots.class.getResourceAsStream("demos/" + demo + ".openui")) {
            if (in == null) throw new IOException("missing demo " + demo);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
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
