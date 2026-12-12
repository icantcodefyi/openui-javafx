package dev.openuifx.examples;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.util.Locale;

final class SheetUI {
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
    static Node glyph(String svgPath, String... classes) {
        var path = new SVGPath();
        path.setContent(svgPath);
        path.getStyleClass().add("glyph");
        path.getStyleClass().addAll(classes);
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

    static ScrollPane scroll(Node content) {
        var pane = style(new ScrollPane(content), "paper-scroll");
        pane.setFitToWidth(true);
        pane.setMinSize(0, 0);
        return pane;
    }
}
