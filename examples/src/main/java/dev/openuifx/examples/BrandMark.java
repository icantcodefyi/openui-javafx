package dev.openuifx.examples;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.image.Image;
import javafx.scene.Group;
import javafx.scene.transform.Scale;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import java.util.Objects;

/** The OPENUI/FX mark: two nested frames, the inner one still being plotted. See docs/brand/BRAND.md. */
final class BrandMark {
    private BrandMark() {}

    /** The mark drawn with live shapes so it follows the paper / graphite theme. */
    static Node create(double size) {
        var frames = new SVGPath();
        frames.setContent("M12 12H52V52H12Z M22 44V22H42V30");
        frames.getStyleClass().add("mark-ink");
        var pen = new SVGPath();
        pen.setContent("M42 30V39");
        pen.getStyleClass().add("mark-pen");
        var tip = new Circle(42, 41, 3.4);
        tip.getStyleClass().add("mark-tip");
        var ticks = new SVGPath();
        ticks.setContent("M4 12h4M12 4v4M52 4v4M56 12h4M4 52h4M12 56v4M52 56v4M56 52h4");
        ticks.getStyleClass().add("mark-ticks");
        var mark = new Group(ticks, frames, pen, tip);
        mark.getTransforms().add(new Scale(size / 64, size / 64, 0, 0));
        // Wrap so layout uses the scaled bounds (a node's own transforms are excluded from its layoutBounds).
        return new Group(mark);
    }

    /** Mark and wordmark side by side, vertically centred. */
    static Node lockup() {
        var box = new HBox(10, create(36), wordmark());
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    /** OPENUI/FX with only the slash in the pen colour. */
    static Node wordmark() {
        var openui = new Text("OPENUI");
        var slash = new Text("/");
        var fx = new Text("FX");
        openui.getStyleClass().add("wordmark");
        slash.getStyleClass().addAll("wordmark", "wordmark-slash");
        fx.getStyleClass().add("wordmark");
        var word = new HBox(openui, slash, fx);
        word.setAlignment(Pos.CENTER_LEFT);
        return word;
    }

    static void applyIcons(Stage stage) {
        for (int size : new int[]{16, 32, 64, 128, 256, 512}) {
            stage.getIcons().add(new Image(Objects.requireNonNull(
                    BrandMark.class.getResourceAsStream("icons/icon-" + size + ".png"))));
        }
    }
}
