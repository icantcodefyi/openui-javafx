package dev.openuifx.examples;

import dev.openuifx.ChatLibrary;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.ChatComponents;
import dev.openuifx.components.StandardComponents;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.transform.Transform;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;

/**
 * Renders the example of every component in the light and dark themes into
 * {@code docs/components/<Name>-light.png} and {@code -dark.png}, 600 px wide at 2x.
 * Run headless with {@code ./gradlew :examples:componentGallery}.
 */
public final class ComponentGalleryRenderer {
    private static final double WIDTH = 600;
    private static final double SCALE = 2;
    private static final double MAX_HEIGHT = 900;

    private ComponentGalleryRenderer() {}

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "docs/components");
        Files.createDirectories(out);
        Platform.startup(() -> {});
        try {
            int written = 0;
            for (boolean chat : new boolean[]{false, true}) {
                for (var section : ComponentGalleryBuilder.sections(chat ? "chat-gallery.openui" : "gallery.openui")) {
                    String name = (chat ? "chat-" : "") + section.names().get(0);
                    for (boolean dark : new boolean[]{false, true}) {
                        Path file = out.resolve(name + (dark ? "-dark.png" : "-light.png"));
                        render(section, chat, dark, file);
                        written++;
                    }
                }
            }
            System.out.println("Wrote " + written + " images to " + out);
        } finally {
            Platform.exit();
        }
    }

    private static void render(ComponentGalleryBuilder.Section section, boolean chat, boolean dark, Path file) throws Exception {
        var mount = new FutureTask<>(() -> {
            OpenUIView view = chat
                    ? new OpenUIView(ChatLibrary.load(), ChatComponents.createRegistry())
                    : new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setDark(dark);
            // The examples use bundled images, served from the jar or the build directory.
            view.setUrlPolicy(url -> url.startsWith("file:") || url.startsWith("jar:") || url.startsWith("https:"));
            view.setUrlOpener(url -> {});
            view.push(section.source() + "\n");
            view.finish();
            view.flush();
            StackPane root = new StackPane(view);
            root.setStyle("-fx-padding: 20; -fx-background-color: " + (dark ? "#141413" : "#F3F0E8") + ";");
            Scene scene = new Scene(root, WIDTH, 10);
            scene.setFill(dark ? Color.web("#141413") : Color.web("#F3F0E8"));
            scene.getStylesheets().add(StandardComponents.stylesheetUrl());
            layout(root);
            if (!view.getErrors().isEmpty()) {
                throw new IllegalStateException(section.names() + ": " + view.getErrors());
            }
            // Show the Modal open, as it looks after its launch button is pressed.
            if (section.names().contains("Modal")) {
                all(root, Button.class).get(0).fire();
                view.flush();
                layout(root);
            }
            return root;
        });
        Platform.runLater(mount);
        StackPane root = mount.get();
        awaitImages(root);
        var capture = new FutureTask<>(() -> {
            layout(root);
            double height = Math.min(MAX_HEIGHT, Math.ceil(root.prefHeight(WIDTH)));
            root.resize(WIDTH, height);
            root.layout();
            var params = new SnapshotParameters();
            params.setTransform(Transform.scale(SCALE, SCALE));
            params.setFill(Color.TRANSPARENT);
            return root.snapshot(params, new WritableImage((int) (WIDTH * SCALE), (int) (height * SCALE)));
        });
        Platform.runLater(capture);
        ImageIO.write(Screenshots.toBuffered(capture.get()), "png", file.toFile());
    }

    private static void layout(Parent root) {
        root.applyCss();
        root.layout();
    }

    /** Bundled images decode in the background; wait until each one has loaded. */
    private static void awaitImages(Parent root) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            var check = new FutureTask<>(() -> {
                layout(root);
                boolean decoded = all(root, ImageView.class).stream()
                        .allMatch(v -> v.getImage() == null || v.getImage().getProgress() >= 1.0);
                boolean placeholders = root.lookupAll(".openui-image-placeholder").stream()
                        .anyMatch(Node::isVisible);
                return decoded && !placeholders;
            });
            Platform.runLater(check);
            if (check.get()) break;
            Thread.sleep(50);
        }
        Thread.sleep(100);
    }

    private static <T extends Node> List<T> all(Node node, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(node)) out.add(type.cast(node));
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) out.addAll(all(child, type));
        return out;
    }
}
