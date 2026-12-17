package dev.openuifx.components.support;

import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

import java.util.Arrays;

/**
 * Holds wide content, such as a table, so that it scrolls sideways in its own region
 * instead of widening the surface around it. Content that fits is stretched to the
 * available width, and the region is as tall as the content.
 *
 * <p>Unlike a {@code ScrollPane} the content is a direct child, so lookups and traversal
 * see it before any skin exists.
 */
public final class SidewaysScroller extends Region {

    private final Region body;
    private final ScrollBar bar = new ScrollBar();
    private final Rectangle clip = new Rectangle();
    private final javafx.beans.value.ChangeListener<Node> focusListener = (obs, old, focused) -> reveal(focused);
    // Height for the last two widths asked. A scroll pane probes with and without its vertical
    // bar, and every probe asks for both minimum and preferred height. Like the size cache of
    // Parent, this lasts until the next requestLayout, which any change below this region sends.
    private final double[] heightFor = {Double.NaN, 0, Double.NaN, 0};

    public SidewaysScroller(Region body) {
        this.body = body;
        getStyleClass().add("openui-sideways-scroll");
        setAccessibleText("Scrollable table");
        bar.setOrientation(Orientation.HORIZONTAL);
        bar.setFocusTraversable(false);
        bar.setVisible(false);
        bar.setAccessibleText("Scroll table sideways");
        bar.valueProperty().addListener((obs, old, next) -> body.setTranslateX(-next.doubleValue()));
        getChildren().addAll(body, bar);
        setMinHeight(USE_PREF_SIZE);
        sceneProperty().addListener((obs, old, next) -> watchFocus(old, next));
        addEventHandler(ScrollEvent.SCROLL, this::onScroll);
        addEventHandler(KeyEvent.KEY_PRESSED, this::onKey);
    }

    /** How far the content reaches past the region; zero when it fits. */
    public double overflow() {
        return Math.max(0, body.minWidth(-1) - getWidth());
    }

    private void watchFocus(Scene old, Scene next) {
        if (old != null) old.focusOwnerProperty().removeListener(focusListener);
        if (next != null) next.focusOwnerProperty().addListener(focusListener);
    }

    private void scrollTo(double value) {
        bar.setValue(Math.max(0, Math.min(bar.getMax(), value)));
    }

    // A vertical wheel is left to the surrounding surface.
    private void onScroll(ScrollEvent event) {
        if (!bar.isVisible() || Math.abs(event.getDeltaX()) <= Math.abs(event.getDeltaY())) return;
        scrollTo(bar.getValue() - event.getDeltaX());
        event.consume();
    }

    private void onKey(KeyEvent event) {
        if (event.getTarget() != this || !bar.isVisible()) return;
        if (event.getCode() == KeyCode.LEFT) scrollTo(bar.getValue() - 48);
        else if (event.getCode() == KeyCode.RIGHT) scrollTo(bar.getValue() + 48);
        else return;
        event.consume();
    }

    private void reveal(Node focused) {
        Node cur = focused;
        while (cur != null && cur != body) cur = cur.getParent();
        if (cur == null || focused == body || !bar.isVisible()) return;
        Bounds target = body.sceneToLocal(focused.localToScene(focused.getBoundsInLocal()));
        double left = bar.getValue();
        if (target.getMinX() < left) scrollTo(target.getMinX());
        else if (target.getMaxX() > left + getWidth()) scrollTo(target.getMaxX() - getWidth());
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }

    @Override
    protected double computePrefWidth(double height) {
        return body.prefWidth(-1);
    }

    @Override
    public void requestLayout() {
        // Parent's constructor can request layout before the fields above exist.
        if (heightFor != null) Arrays.fill(heightFor, Double.NaN);
        super.requestLayout();
    }

    @Override
    protected double computePrefHeight(double width) {
        if (width == heightFor[0]) return heightFor[1];
        if (width == heightFor[2]) return heightFor[3];
        double height = measureHeight(width);
        heightFor[2] = heightFor[0];
        heightFor[3] = heightFor[1];
        heightFor[0] = width;
        heightFor[1] = height;
        return height;
    }

    private double measureHeight(double width) {
        double min = body.minWidth(-1);
        boolean overflows = width >= 0 && min > width + 0.5;
        double height = body.prefHeight(overflows ? min : width);
        return overflows ? height + bar.prefHeight(-1) : height;
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        double contentWidth = Math.max(width, body.minWidth(-1));
        boolean overflows = contentWidth > width + 0.5;
        double barHeight = overflows ? bar.prefHeight(-1) : 0;
        body.resizeRelocate(0, 0, contentWidth, getHeight() - barHeight);

        bar.setVisible(overflows);
        // A keyboard user needs to reach the region only while there is something to scroll to.
        setFocusTraversable(overflows);
        bar.setMax(overflows ? contentWidth - width : 0);
        bar.setVisibleAmount(overflows ? width * bar.getMax() / contentWidth : 0);
        scrollTo(bar.getValue());
        if (overflows) {
            bar.resizeRelocate(0, getHeight() - barHeight, width, barHeight);
            clip.setWidth(width);
            clip.setHeight(getHeight());
            setClip(clip);
        } else {
            // Leave focus rings and borders unclipped while everything fits.
            setClip(null);
        }
    }
}
