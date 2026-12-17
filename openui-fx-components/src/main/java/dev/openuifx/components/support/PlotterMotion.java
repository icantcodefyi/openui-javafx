package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Line;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Signature Instrument / Technical Drawing entrance motion and corner registration chrome.
 *
 * <p>When a component first mounts while {@link RenderContext#isStreaming()} is true,
 * its top rule draws left-to-right (~180ms) and content fades in (120ms), like a pen plotter.
 * Existing nodes are never re-animated, and static renders appear immediately at full opacity.
 */
public final class PlotterMotion {

    private static final String PROP_ANIMATED = "openui.plotter.animated";
    private static final double TICK_LEN = 6.0;

    private PlotterMotion() {}

    private static boolean isInShowingWindow(Node node) {
        Scene scene = node.getScene();
        if (scene == null) return false;
        Window window = scene.getWindow();
        return window != null && window.isShowing();
    }

    /**
     * Plays a subtle 120ms content fade-in on first mount during streaming,
     * only when attached to a live showing Window (never hides off-screen snapshots).
     */
    public static void animateEntrance(Node node, RenderContext ctx) {
        if (node == null || ctx == null || !ctx.isStreaming()) return;
        if (Boolean.TRUE.equals(node.getProperties().get(PROP_ANIMATED))) return;
        node.getProperties().put(PROP_ANIMATED, Boolean.TRUE);

        Platform.runLater(() -> {
            if (!isInShowingWindow(node) || !node.isVisible()) return;
            node.setOpacity(0.0);
            FadeTransition fade = new FadeTransition(Duration.millis(120), node);
            fade.setFromValue(0.0);
            fade.setToValue(1.0);
            fade.setInterpolator(Interpolator.EASE_OUT);
            fade.setOnFinished(e -> node.setOpacity(1.0));
            fade.play();
        });
    }

    /**
     * Lightweight, mouse-transparent drafting overlay for ruled card frames:
     * renders crisp 6px corner registration ticks at all four corners and supports
     * a 180ms left-to-right top plotter-rule draw animation on first streaming mount.
     */
    public static final class DraftingOverlay extends Pane {
        private final Line tlH = tickLine();
        private final Line tlV = tickLine();
        private final Line trH = tickLine();
        private final Line trV = tickLine();
        private final Line blH = tickLine();
        private final Line blV = tickLine();
        private final Line brH = tickLine();
        private final Line brV = tickLine();
        private final Line topRule = new Line();
        private boolean ruleAnimating;
        private double ruleProgress = 1.0;
        private double lastW = -1;
        private double lastH = -1;

        public DraftingOverlay() {
            setMouseTransparent(true);
            setPickOnBounds(false);
            AccessibilitySupport.markDecorative(this);
            getStyleClass().add("openui-drafting-overlay");
            topRule.getStyleClass().add("openui-plotter-rule");
            topRule.setManaged(false);
            topRule.setVisible(false);
            AccessibilitySupport.markDecorative(topRule);
            getChildren().addAll(tlH, tlV, trH, trV, blH, blV, brH, brV, topRule);
        }

        private static Line tickLine() {
            Line l = new Line();
            l.getStyleClass().add("openui-corner-tick");
            l.setStrokeWidth(1.0);
            l.setManaged(false);
            AccessibilitySupport.markDecorative(l);
            return l;
        }

        @Override protected double computeMinWidth(double height) { return 0; }
        @Override protected double computeMinHeight(double width) { return 0; }
        @Override protected double computePrefWidth(double height) { return 0; }
        @Override protected double computePrefHeight(double width) { return 0; }

        /**
         * Plays the 180ms left-to-right top rule draw + 120ms content fade-in once during streaming,
         * only when attached to a live showing Window (never hides off-screen snapshots).
         */
        public void playEntrance(Node content, RenderContext ctx) {
            if (ctx == null || !ctx.isStreaming()) return;
            if (Boolean.TRUE.equals(getProperties().get(PROP_ANIMATED))) return;
            getProperties().put(PROP_ANIMATED, Boolean.TRUE);

            Platform.runLater(() -> {
                if (!isInShowingWindow(this) || !isVisible()) return;
                ruleAnimating = true;
                ruleProgress = 0.0;
                topRule.setVisible(true);
                topRule.setOpacity(1.0);

                javafx.beans.property.SimpleDoubleProperty prog = new javafx.beans.property.SimpleDoubleProperty(0.0);
                prog.addListener((obs, o, n) -> {
                    ruleProgress = n.doubleValue();
                    updateRuleGeometry();
                });
                Timeline smoothRule = new Timeline(
                        new KeyFrame(Duration.ZERO, new KeyValue(prog, 0.0)),
                        new KeyFrame(Duration.millis(180), new KeyValue(prog, 1.0, Interpolator.EASE_OUT))
                );
                smoothRule.setOnFinished(e -> {
                    FadeTransition ruleFade = new FadeTransition(Duration.millis(140), topRule);
                    ruleFade.setFromValue(1.0);
                    ruleFade.setToValue(0.0);
                    ruleFade.setOnFinished(ev -> {
                        ruleAnimating = false;
                        topRule.setVisible(false);
                    });
                    ruleFade.play();
                });

                if (content != null) {
                    content.setOpacity(0.0);
                    FadeTransition contentFade = new FadeTransition(Duration.millis(120), content);
                    contentFade.setFromValue(0.0);
                    contentFade.setToValue(1.0);
                    contentFade.setInterpolator(Interpolator.EASE_OUT);
                    contentFade.setOnFinished(e -> content.setOpacity(1.0));
                    new ParallelTransition(smoothRule, contentFade).play();
                } else {
                    smoothRule.play();
                }
            });
        }

        private void updateRuleGeometry() {
            double w = getWidth();
            topRule.setStartX(0.5);
            topRule.setStartY(0.5);
            topRule.setEndX(Math.max(0.5, (w - 0.5) * ruleProgress));
            topRule.setEndY(0.5);
        }

        @Override
        protected void layoutChildren() {
            double w = getWidth();
            double h = getHeight();
            if (w < 16 || h < 16) return;

            if (w != lastW || h != lastH) {
                lastW = w;
                lastH = h;
                double t = Math.min(TICK_LEN, Math.min(w, h) * 0.25);
                double x0 = 0.5;
                double y0 = 0.5;
                double x1 = w - 0.5;
                double y1 = h - 0.5;

                setLine(tlH, x0, y0, x0 + t, y0);
                setLine(tlV, x0, y0, x0, y0 + t);

                setLine(trH, x1 - t, y0, x1, y0);
                setLine(trV, x1, y0, x1, y0 + t);

                setLine(blH, x0, y1, x0 + t, y1);
                setLine(blV, x0, y1 - t, x0, y1);

                setLine(brH, x1 - t, y1, x1, y1);
                setLine(brV, x1, y1 - t, x1, y1);
            }

            if (ruleAnimating) {
                updateRuleGeometry();
            }
        }

        private static void setLine(Line line, double sx, double sy, double ex, double ey) {
            line.setStartX(sx);
            line.setStartY(sy);
            line.setEndX(ex);
            line.setEndY(ey);
        }
    }

    /**
     * Ensures a {@link Region} uses computed/pref size cleanly without unintended stretch.
     */
    public static void lockToPrefSize(Region region) {
        region.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
    }
}
