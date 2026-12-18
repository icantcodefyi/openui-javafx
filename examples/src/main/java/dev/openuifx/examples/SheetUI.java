package dev.openuifx.examples;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;

final class SheetUI {
    static final String ICON_PLAY = "M3 2 L10 6 L3 10 Z";
    static final String ICON_PAUSE = "M2.5 2 H5 V10 H2.5 Z M7 2 H9.5 V10 H7 Z";
    static final String ICON_STEP = "M2 2 L7.5 6 L2 10 Z M8.5 2 H10 V10 H8.5 Z";
    static final String ICON_RESET = "M9.5 6 A3.8 3.8 0 1 1 8.4 3.3 M8.8 1.5 L8.8 4 L6.3 4";
    static final String ICON_PRESENT = "M1.5 2.5 H10.5 V9.5 H1.5 Z M4.5 4.5 L8 6 L4.5 7.5 Z";

    private SheetUI() {}

    static <T extends Node> T style(T node, String... styles) {
        node.getStyleClass().addAll(styles);
        return node;
    }

    static Label label(String text, String... classes) {
        var label = style(style(new Label(text), "sheet-text"), classes);
        if (label.getStyleClass().contains("micro") && isTrackableLegend(text)) {
            applyTracked(label, text);
        }
        return label;
    }

    private static boolean isTrackableLegend(String text) {
        if (text == null || text.isEmpty() || text.contains("\n")) return false;
        return text.equals(text.toUpperCase(Locale.ROOT)) && text.matches("[A-Z0-9/ ·:—-]+") && text.matches(".*[A-Z].*");
    }

    static void setTrackedText(Label label, String text) {
        label.setText(text);
        if (isTrackableLegend(text)) {
            applyTracked(label, text);
        } else {
            label.setGraphic(null);
            label.setContentDisplay(ContentDisplay.LEFT);
        }
    }

    private static void applyTracked(Label label, String text) {
        label.setAccessibleText(text);
        // JavaFX Text has no tracking property. Space uppercase mono legends uniformly by 1px.
        var letters = new HBox(1);
        letters.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < text.length(); i++) {
            letters.getChildren().add(style(new Text(String.valueOf(text.charAt(i))), "letter"));
        }
        label.setGraphic(letters);
        label.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    }

    /** Crisp 12x12 technical-drawing vector glyph (no emoji). */
    static Node glyph(String svgPath, boolean stroked) {
        var path = new SVGPath();
        path.setContent(svgPath);
        path.getStyleClass().add(stroked ? "glyph-stroke" : "glyph-fill");
        var box = new StackPane(path);
        box.setMinSize(12, 12);
        box.setPrefSize(12, 12);
        box.setMaxSize(12, 12);
        return box;
    }

    static Button button(String title, String hint, Runnable action) {
        Button button = style(new Button(title), "key");
        button.setOnAction(e -> action.run());
        button.setMinWidth(Region.USE_PREF_SIZE);
        if (hint != null) {
            button.setAccessibleText(hint);
            Tooltip tooltip = new Tooltip(hint);
            tooltip.setShowDelay(Duration.millis(300));
            button.setTooltip(tooltip);
        }
        return button;
    }

    /** Full-width sidebar button with title flush-left and shortcut aligned flush-right. */
    static Button navButton(String title, String shortcut, String hint, Runnable action, String... classes) {
        Button button = style(button(title, hint, action), classes);
        var left = style(new Label(title), "sheet-text", "nav-label");
        var right = label(shortcut, "shortcut");
        var content = row(8, left, gap(), right);
        content.setMaxWidth(Double.MAX_VALUE);
        button.setGraphic(content);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setMaxWidth(Double.MAX_VALUE);
        return button;
    }

    static void updateNavLabel(Button button, String title, String shortcut) {
        button.setText(title);
        if (button.getGraphic() instanceof HBox box && box.getChildren().size() >= 3) {
            if (box.getChildren().get(0) instanceof Label l) l.setText(title);
            if (box.getChildren().get(2) instanceof Label r) r.setText(shortcut);
        }
    }

    static HBox row(double gap, Node... items) {
        var box = new HBox(gap, items);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    static <T extends Region> T expand(T node) {
        HBox.setHgrow(node, Priority.ALWAYS);
        VBox.setVgrow(node, Priority.ALWAYS);
        return node;
    }

    static Region gap() { return expand(new Region()); }

    /** Shows or hides a node, and takes it out of layout while hidden. */
    static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /**
     * Sets a status line such as {@code [ STREAMING ]} and its dot. The kind is
     * {@code active} or {@code error} (vermilion), {@code warn} (ochre) or anything else (idle).
     */
    static void status(Label label, Circle dot, String word, String kind) {
        label.setText("[ " + word + " ]");
        label.getStyleClass().removeAll("signal", "ochre-text", "muted");
        dot.getStyleClass().removeAll("active-dot", "warn-dot", "idle-dot");
        switch (kind) {
            case "active", "error" -> {
                label.getStyleClass().add("signal");
                dot.getStyleClass().add("active-dot");
            }
            case "warn" -> {
                label.getStyleClass().add("ochre-text");
                dot.getStyleClass().add("warn-dot");
            }
            default -> {
                label.getStyleClass().add("muted");
                dot.getStyleClass().add("idle-dot");
            }
        }
    }

    /** A UTF-8 text resource next to the given class. */
    static String resource(Class<?> owner, String name) {
        try (var in = Objects.requireNonNull(owner.getResourceAsStream(name), name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static ScrollPane scroll(Node content) {
        var pane = style(new ScrollPane(content), "paper-scroll");
        pane.setFitToWidth(true);
        pane.setMinSize(0, 0);
        return pane;
    }
}
