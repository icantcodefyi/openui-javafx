package dev.openuifx.examples;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.text.Text;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.Duration;

final class SheetUI {
    private SheetUI() {}

    static <T extends Node> T style(T node, String... styles) {
        node.getStyleClass().addAll(styles);
        return node;
    }

    static Label label(String text, String... classes) {
        var label = style(style(new Label(text), "sheet-text"), classes);
        if (label.getStyleClass().contains("micro") && text.matches("[A-Z ]+")) {
            label.setAccessibleText(text);
            // JavaFX Text has no tracking property. Space the short, static legends by one pixel.
            var letters = new HBox(1);
            for (String c : text.split("")) letters.getChildren().add(style(new Text(c), "letter"));
            label.setGraphic(letters);
            label.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }
        return label;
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
