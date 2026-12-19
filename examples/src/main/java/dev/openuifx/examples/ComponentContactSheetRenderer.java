package dev.openuifx.examples;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ComponentFonts;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.transform.Transform;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static dev.openuifx.examples.VideoRenderer.fx;

/**
 * Renders every standard OpenUI component in light and dark themes to individual PNG tiles
 * and composes two contact sheets ({@code components-light.png} and {@code components-dark.png})
 * under {@code build/reports/components/}.
 *
 * <p>Run headlessly with {@code ./gradlew componentContactSheet}.
 */
public final class ComponentContactSheetRenderer {

    private static final int COLUMNS = 5;
    private static final int TILE_WIDTH = 440;
    private static final int MAX_TILE_HEIGHT = 460;
    private static final int GAP = 16;
    private static final int MARGIN = 24;
    private static final double SCALE = 1.0;

    private ComponentContactSheetRenderer() {}

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "build/reports/components");
        Path tilesDir = out.resolve("tiles");
        Files.createDirectories(tilesDir);

        List<ComponentGalleryBuilder.Section> sections = ComponentGalleryBuilder.sections("gallery.openui");
        verifyAll82Covered(sections);

        Platform.startup(() -> {});
        try {
            fx(() -> {
                ComponentFonts.ensureLoaded();
                return null;
            });

            for (boolean dark : new boolean[]{false, true}) {
                String mode = dark ? "dark" : "light";
                List<BufferedImage> tiles = new ArrayList<>(sections.size());
                for (ComponentGalleryBuilder.Section section : sections) {
                    BufferedImage tile = renderTile(section, dark);
                    Path tilePath = tilesDir.resolve(section.names().get(0) + "-" + mode + ".png");
                    ImageIO.write(tile, "png", tilePath.toFile());
                    tiles.add(tile);
                }
                BufferedImage sheet = composeSheet(tiles, sections.size(), dark);
                Path sheetPath = out.resolve("components-" + mode + ".png");
                ImageIO.write(sheet, "png", sheetPath.toFile());
                System.out.println("Wrote " + sheetPath + " (" + sheet.getWidth() + "x" + sheet.getHeight()
                        + ", " + tiles.size() + " tiles)");
            }
        } finally {
            Platform.exit();
        }
    }

    private static void verifyAll82Covered(List<ComponentGalleryBuilder.Section> sections) {
        Set<String> covered = new LinkedHashSet<>();
        for (ComponentGalleryBuilder.Section s : sections) {
            covered.addAll(s.names());
        }
        List<String> missing = StandardComponents.ALL_COMPONENT_NAMES.stream()
                .filter(name -> !covered.contains(name))
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("gallery.openui is missing standard components: " + missing);
        }
    }

    private static BufferedImage renderTile(ComponentGalleryBuilder.Section section, boolean dark) throws Exception {
        String surface = dark ? "#141413" : "#F3F0E8";
        String headerBg = dark ? "#1C1B19" : "#EAE6DC";
        String border = dark ? "#2C2B28" : "#D5D0C4";
        String titleColor = dark ? "#ECE8DE" : "#1A1A18";

        VBox tile = fx(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setDark(dark);
            view.setUrlPolicy(url -> url.startsWith("file:") || url.startsWith("jar:")
                    || url.startsWith("data:") || url.startsWith("https:"));
            view.setUrlOpener(url -> {});
            view.push(section.source() + "\n");
            view.finish();
            view.flush();

            Label headerLabel = new Label(String.join(" · ", section.names()));
            headerLabel.setStyle("-fx-font-family: 'IBM Plex Mono', monospace; -fx-font-size: 11px; "
                    + "-fx-font-weight: 600; -fx-text-fill: " + titleColor + ";");
            headerLabel.setWrapText(true);

            HBox header = new HBox(headerLabel);
            header.setAlignment(Pos.CENTER_LEFT);
            header.setPadding(new Insets(7, 12, 7, 12));
            header.setStyle("-fx-background-color: " + headerBg + "; "
                    + "-fx-border-color: transparent transparent " + border + " transparent; "
                    + "-fx-border-width: 0 0 1 0;");

            StackPane body = new StackPane(view);
            body.setAlignment(Pos.TOP_LEFT);
            body.setPadding(new Insets(10, 12, 12, 12));
            body.setStyle("-fx-background-color: " + surface + ";");

            VBox card = new VBox(header, body);
            card.setFillWidth(true);
            card.setStyle("-fx-background-color: " + surface + "; "
                    + "-fx-border-color: " + border + "; -fx-border-width: 1;");

            Scene scene = new Scene(card, TILE_WIDTH, 10);
            scene.setFill(Color.web(surface));
            scene.getStylesheets().add(StandardComponents.stylesheetUrl());
            layout(card);
            if (!view.getErrors().isEmpty()) {
                throw new IllegalStateException(section.names() + ": " + view.getErrors());
            }
            if (section.names().contains("Modal")) {
                all(card, Button.class).get(0).fire();
                view.flush();
                layout(card);
            }
            return card;
        });

        awaitImages(tile);

        WritableImage image = fx(() -> {
            layout(tile);
            double naturalHeight = Math.ceil(tile.prefHeight(TILE_WIDTH));
            double height = Math.max(48.0, Math.min(MAX_TILE_HEIGHT, naturalHeight));
            tile.resize(TILE_WIDTH, height);
            tile.applyCss();
            tile.layout();
            SnapshotParameters params = new SnapshotParameters();
            params.setTransform(Transform.scale(SCALE, SCALE));
            params.setFill(Color.web(surface));
            return tile.snapshot(params, new WritableImage((int) (TILE_WIDTH * SCALE), (int) (height * SCALE)));
        });
        return Screenshots.toBuffered(image);
    }

    private static BufferedImage composeSheet(List<BufferedImage> tiles, int tileCount, boolean dark) throws Exception {
        int sheetWidth = MARGIN * 2 + COLUMNS * TILE_WIDTH + (COLUMNS - 1) * GAP;
        BufferedImage banner = renderBanner(sheetWidth - MARGIN * 2, tileCount, dark);
        int topY = MARGIN + banner.getHeight() + GAP;

        // Shortest-column masonry keeps related tiles compact without vertical voids.
        int[] colY = new int[COLUMNS];
        for (int i = 0; i < COLUMNS; i++) colY[i] = topY;

        record Placement(BufferedImage img, int x, int y) {}
        List<Placement> placements = new ArrayList<>(tiles.size());
        for (BufferedImage tile : tiles) {
            int bestCol = 0;
            for (int c = 1; c < COLUMNS; c++) {
                if (colY[c] < colY[bestCol]) bestCol = c;
            }
            int x = MARGIN + bestCol * (TILE_WIDTH + GAP);
            int y = colY[bestCol];
            placements.add(new Placement(tile, x, y));
            colY[bestCol] = y + tile.getHeight() + GAP;
        }

        int maxColY = topY;
        for (int y : colY) maxColY = Math.max(maxColY, y);
        int sheetHeight = maxColY - GAP + MARGIN;

        BufferedImage sheet = new BufferedImage(sheetWidth, sheetHeight, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setColor(dark ? new java.awt.Color(0x0D, 0x0D, 0x0C) : new java.awt.Color(0xE8, 0xE3, 0xD8));
            g.fillRect(0, 0, sheetWidth, sheetHeight);
            g.drawImage(banner, MARGIN, MARGIN, null);
            for (Placement p : placements) {
                g.drawImage(p.img(), p.x(), p.y(), null);
            }
        } finally {
            g.dispose();
        }
        return sheet;
    }

    private static BufferedImage renderBanner(int width, int tileCount, boolean dark) throws Exception {
        String bg = dark ? "#141413" : "#F3F0E8";
        String border = dark ? "#2C2B28" : "#D5D0C4";
        String fg = dark ? "#ECE8DE" : "#1A1A18";
        String muted = dark ? "#9C988F" : "#66645E";
        String themeName = dark ? "Dark theme (Graphite)" : "Light theme (Paper)";

        WritableImage image = fx(() -> {
            Label title = new Label("OpenUI/FX standard components");
            title.setStyle("-fx-font-family: 'IBM Plex Sans', sans-serif; -fx-font-size: 18px; "
                    + "-fx-font-weight: 600; -fx-text-fill: " + fg + ";");

            Label meta = new Label("82 standard components across " + tileCount + " tiles · " + themeName);
            meta.setStyle("-fx-font-family: 'IBM Plex Mono', monospace; -fx-font-size: 12px; "
                    + "-fx-text-fill: " + muted + ";");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            HBox bar = new HBox(12, title, spacer, meta);
            bar.setAlignment(Pos.CENTER_LEFT);
            bar.setPadding(new Insets(12, 16, 12, 16));
            bar.setStyle("-fx-background-color: " + bg + "; "
                    + "-fx-border-color: " + border + "; -fx-border-width: 1;");

            Scene scene = new Scene(bar, width, 10);
            scene.setFill(Color.web(bg));
            scene.getStylesheets().add(StandardComponents.stylesheetUrl());
            layout(bar);
            double h = Math.ceil(bar.prefHeight(width));
            bar.resize(width, h);
            bar.applyCss();
            bar.layout();
            return bar.snapshot(null, new WritableImage(width, (int) h));
        });
        return Screenshots.toBuffered(image);
    }

    private static void layout(Parent root) {
        root.applyCss();
        root.layout();
    }

    private static void awaitImages(Parent root) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            boolean ready = fx(() -> {
                layout(root);
                boolean decoded = all(root, ImageView.class).stream()
                        .allMatch(v -> v.getImage() == null || v.getImage().getProgress() >= 1.0);
                boolean placeholders = root.lookupAll(".openui-image-placeholder").stream()
                        .anyMatch(Node::isVisible);
                return decoded && !placeholders;
            });
            if (ready) break;
            Thread.sleep(50);
        }
        Thread.sleep(50);
    }

    private static <T extends Node> List<T> all(Node node, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(node)) out.add(type.cast(node));
        if (node instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) out.addAll(all(child, type));
        }
        return out;
    }
}
