package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import dev.openuifx.api.Themes;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;

/** Sizing and scrolling for dialogs whose body can be taller than the screen. */
public final class BoundedDialog {

    /** Gap kept between a dialog and the edge of the screen's visual bounds. */
    public static final double SCREEN_MARGIN = 32;

    private BoundedDialog() {}

    public static void applyTheme(Parent wrapper, RenderContext ctx) {
        wrapper.setStyle(Themes.cssTokens(ctx.theme()));
        boolean dark = ComponentSupport.isDark(ctx);
        ComponentSupport.setStyleFlag(wrapper, "openui-dark", dark);
        ComponentSupport.setStyleFlag(wrapper, "dark", dark);
    }

    /**
     * A fit-to-width scroll region for a dialog body. It prefers the height of its content,
     * so it only scrolls once the dialog around it cannot grow any further.
     */
    public static ScrollPane scroller(Region content) {
        ScrollPane pane = new ScrollPane(content) {
            @Override
            public Orientation getContentBias() {
                return Orientation.HORIZONTAL;
            }

            @Override
            protected double computePrefHeight(double width) {
                Insets in = getInsets();
                double inner = width < 0 ? -1 : width - in.getLeft() - in.getRight();
                return content.prefHeight(inner) + in.getTop() + in.getBottom();
            }
        };
        pane.getStyleClass().add("openui-dialog-scroll");
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.setFocusTraversable(false);
        pane.setMinHeight(48);
        VBox.setVgrow(pane, javafx.scene.layout.Priority.ALWAYS);
        return pane;
    }

    /** Keeps the focused control of {@code scene} inside the visible part of {@code pane}. */
    public static void revealFocus(Scene scene, ScrollPane pane) {
        scene.focusOwnerProperty().addListener((obs, old, focused) -> reveal(pane, focused));
    }

    private static void reveal(ScrollPane pane, Node focused) {
        Node content = pane.getContent();
        Node cur = focused;
        while (cur != null && cur != content) cur = cur.getParent();
        if (cur == null || focused == content || pane.getScene() == null) return;
        pane.getScene().getRoot().layout();

        double viewport = pane.getViewportBounds().getHeight();
        double range = content.getLayoutBounds().getHeight() - viewport;
        if (viewport <= 0 || range <= 0) return;
        Bounds target = content.sceneToLocal(focused.localToScene(focused.getBoundsInLocal()));
        double top = pane.getVvalue() * range;
        double pad = 8;
        double next = top;
        if (target.getMinY() - pad < top) next = target.getMinY() - pad;
        else if (target.getMaxY() + pad > top + viewport) next = target.getMaxY() + pad - viewport;
        if (next != top) pane.setVvalue(Math.max(0, Math.min(1, next / range)));
    }

    /**
     * Sizes a showing stage to its content, capped by the visual bounds of the screen its
     * owner is on, and keeps it inside those bounds. With {@code shrink} false the stage
     * only grows, and only when the content now wants more than it did last time, so a
     * size the user chose is left alone.
     */
    public static void fit(Stage stage, boolean shrink) {
        Scene scene = stage.getScene();
        if (scene == null || !stage.isShowing()) return;
        Parent root = scene.getRoot();
        root.applyCss();
        Rectangle2D screen = screenOf(stage.getOwner() != null ? stage.getOwner() : stage).getVisualBounds();

        // The scene offset is the window decoration. It stays valid while a resize is pending.
        double decoW = 2 * finite(scene.getX());
        double decoH = finite(scene.getY()) + finite(scene.getX());
        double maxW = screen.getWidth() - 2 * SCREEN_MARGIN;
        double maxH = screen.getHeight() - 2 * SCREEN_MARGIN;

        double width = Math.min(root.prefWidth(-1) + decoW, maxW);
        width = settle(stage, "openui.dialog.width", width, stage.getWidth(), shrink);
        double height = Math.min(root.prefHeight(width - decoW) + decoH, maxH);
        height = settle(stage, "openui.dialog.height", height, stage.getHeight(), shrink);

        if (Math.abs(width - stage.getWidth()) > 0.5) stage.setWidth(width);
        if (Math.abs(height - stage.getHeight()) > 0.5) stage.setHeight(height);
        keepInside(stage, screen, width, height);
    }

    private static double settle(Stage stage, String key, double wanted, double current, boolean shrink) {
        Object before = stage.getProperties().put(key, wanted);
        if (shrink) return wanted;
        boolean wantsMore = !(before instanceof Double last) || wanted > last + 0.5;
        return wantsMore ? Math.max(wanted, finite(current)) : current;
    }

    private static void keepInside(Stage stage, Rectangle2D screen, double width, double height) {
        if (!Double.isNaN(stage.getX())) {
            double x = Math.max(screen.getMinX(), Math.min(stage.getX(), screen.getMaxX() - width - SCREEN_MARGIN / 2));
            if (x != stage.getX()) stage.setX(x);
        }
        if (!Double.isNaN(stage.getY())) {
            double y = Math.max(screen.getMinY(), Math.min(stage.getY(), screen.getMaxY() - height - SCREEN_MARGIN / 2));
            if (y != stage.getY()) stage.setY(y);
        }
    }

    private static Screen screenOf(Window window) {
        if (!Double.isNaN(window.getX()) && !Double.isNaN(window.getY())) {
            List<Screen> screens = Screen.getScreensForRectangle(window.getX(), window.getY(),
                    Math.max(1, finite(window.getWidth())), Math.max(1, finite(window.getHeight())));
            if (!screens.isEmpty()) return screens.get(0);
        }
        return Screen.getPrimary();
    }

    private static double finite(double value) {
        return Double.isFinite(value) ? value : 0;
    }
}
