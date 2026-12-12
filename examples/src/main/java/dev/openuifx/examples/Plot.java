package dev.openuifx.examples;

import javafx.animation.Interpolator;
import javafx.animation.ScaleTransition;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import static dev.openuifx.examples.SheetUI.*;

final class Plot extends StackPane {
    final VBox content = style(new VBox(16), "plot-content");
    final ScrollPane paper = scroll(content);
    private final Canvas grid = new Canvas();

    /** Technical-drawing overlay showing the live pen-plotter highlight on the active streaming component. */
    private final Pane overlay = new Pane();
    private final Rectangle overlayClip = new Rectangle();
    private final Rectangle frame = style(new Rectangle(), "plot-active-frame");
    private final Region leftRail = style(new Region(), "plot-active-rail");
    private final Region topRule = style(new Region(), "plot-active-rule");
    private final ScaleTransition topDraw = new ScaleTransition(Duration.millis(180), topRule);
    private final Circle penDot = style(new Circle(3), "plot-pen-dot");
    private final Label tag = style(new Label(), "plot-active-tag");
    private final Line[] ticks = new Line[8];

    private final StackPane shade = style(new StackPane(), "settings-shade");
    private boolean dark;
    private Node activeTarget;
    private String activeLabel = "";
    private String animatedId = "";

    Plot() {
        setMinSize(0, 0);
        grid.setManaged(false);
        grid.setMouseTransparent(true);

        overlay.setMouseTransparent(true);
        overlay.setManaged(false);
        overlay.setClip(overlayClip);
        frame.setManaged(false);
        leftRail.setManaged(false);
        topRule.setManaged(false);
        penDot.setManaged(false);
        tag.setManaged(false);
        for (int i = 0; i < ticks.length; i++) {
            ticks[i] = style(new Line(), "plot-active-tick");
            ticks[i].setManaged(false);
        }
        overlay.getChildren().addAll(frame, leftRail, topRule, penDot, tag);
        overlay.getChildren().addAll(ticks);
        overlay.setVisible(false);

        topDraw.setFromX(0);
        topDraw.setToX(1);
        topDraw.setInterpolator(Interpolator.EASE_OUT);

        paper.vvalueProperty().addListener(o -> positionHighlight());
        paper.hvalueProperty().addListener(o -> positionHighlight());

        shade.setPadding(new Insets(16));
        shade.setAlignment(Pos.TOP_RIGHT);
        shade.setOnMousePressed(e -> { if (e.getTarget() == shade) closeSettings(); });

        getChildren().addAll(grid, paper, overlay);
    }

    void settings(VBox fields) {
        if (closeSettings()) return;
        fields.setMaxSize(360, Region.USE_PREF_SIZE);
        shade.getChildren().setAll(fields);
        getChildren().add(shade);
    }

    boolean closeSettings() {
        return getChildren().remove(shade);
    }

    /** Highlight the component currently being plotted on the drafting sheet. */
    void highlight(Node target, String statementId, boolean newlyMounted) {
        if (target == null || target.getScene() == null || statementId == null || statementId.isEmpty()) {
            clearHighlight();
            return;
        }
        activeTarget = target;
        activeLabel = "PLOTTING · " + statementId;
        tag.setText(activeLabel);
        overlay.setVisible(true);
        positionHighlight();
        if (newlyMounted && !statementId.equals(animatedId)) {
            animatedId = statementId;
            topDraw.stop();
            topRule.setScaleX(1);
            topDraw.playFromStart();
        }
    }

    void clearHighlight() {
        activeTarget = null;
        activeLabel = "";
        animatedId = "";
        topDraw.stop();
        overlay.setVisible(false);
    }

    private void positionHighlight() {
        if (!overlay.isVisible() || activeTarget == null || activeTarget.getScene() == null || getScene() == null) {
            return;
        }
        Bounds sceneBounds = activeTarget.localToScene(activeTarget.getLayoutBounds());
        if (sceneBounds == null || sceneBounds.getWidth() < 4 || sceneBounds.getHeight() < 4) {
            overlay.setVisible(false);
            return;
        }
        Bounds local = overlay.sceneToLocal(sceneBounds);
        double pad = 6;
        double x = Math.round(local.getMinX() - pad) + 0.5;
        double y = Math.round(local.getMinY() - pad) + 0.5;
        double w = Math.round(local.getWidth() + pad * 2);
        double h = Math.round(local.getHeight() + pad * 2);
        if (w < 12 || h < 12) return;

        frame.setX(x);
        frame.setY(y);
        frame.setWidth(w);
        frame.setHeight(h);

        leftRail.resizeRelocate(x - 1, y, 3, h);
        topRule.resizeRelocate(x, y - 0.5, w, 2);
        penDot.setCenterX(x + w);
        penDot.setCenterY(y + 0.5);

        // Corner registration L-ticks (8px arms)
        double arm = 8;
        setTick(0, x, y, x + arm, y);
        setTick(1, x, y, x, y + arm);
        setTick(2, x + w - arm, y, x + w, y);
        setTick(3, x + w, y, x + w, y + arm);
        setTick(4, x, y + h, x + arm, y + h);
        setTick(5, x, y + h - arm, x, y + h);
        setTick(6, x + w - arm, y + h, x + w, y + h);
        setTick(7, x + w, y + h - arm, x + w, y + h);

        tag.applyCss();
        double tw = Math.max(88, tag.prefWidth(-1));
        double th = Math.max(18, tag.prefHeight(-1));
        double tx = Math.max(x + 6, x + w - tw);
        double below = y + h + 3;
        double ty = (below + th <= getHeight() - 8) ? below : Math.max(6, y - th - 3);
        tag.resizeRelocate(tx, ty, tw, th);
    }

    private void setTick(int i, double x1, double y1, double x2, double y2) {
        ticks[i].setStartX(x1);
        ticks[i].setStartY(y1);
        ticks[i].setEndX(x2);
        ticks[i].setEndY(y2);
    }

    void dark(boolean dark) {
        this.dark = dark;
        redraw();
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        double w = getWidth(), h = getHeight();
        overlay.resizeRelocate(0, 0, w, h);
        overlayClip.setWidth(w);
        overlayClip.setHeight(h);
        if (grid.getWidth() != w || grid.getHeight() != h) redraw();
        positionHighlight();
    }

    private void redraw() {
        double w = getWidth(), h = getHeight();
        grid.setWidth(w);
        grid.setHeight(h);
        var g = grid.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        g.setFill(Color.web(dark ? "#3A3934" : "#CFCABD"));
        for (int x = 16; x < w; x += 16)
            for (int y = 16; y < h; y += 16) g.fillRect(x, y, 1, 1);
        g.setStroke(Color.web(dark ? "#8E8A80" : "#7A7770"));
        for (double x : new double[]{14.5, w - 18.5}) {
            for (double y : new double[]{14.5, h - 14.5}) {
                g.strokeLine(x - 5, y, x + 5, y);
                g.strokeLine(x, y - 5, x, y + 5);
            }
        }
    }
}
