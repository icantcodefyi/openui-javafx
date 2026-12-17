package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;

import java.util.List;
import java.util.Objects;

/**
 * The hover tooltip of a chart, as react-ui's {@code ChartTooltip} draws it: a heading (the
 * category, slice or series), a rule, then one row per value with the series color, its name and
 * its value. A JavaFX {@link Tooltip} shows it beside the pointer and follows it, without the
 * usual show delay, and hides when the pointer leaves the chart or the resolver finds nothing.
 */
public final class ChartHover {
    private ChartHover() {}

    /** One row of the tooltip. */
    public record Item(String name, String value, Color color) {}

    /** What the tooltip shows. */
    public record Payload(String label, List<Item> items) {
        public Payload {
            items = List.copyOf(items);
        }
    }

    /** Finds what lies under the pointer. */
    @FunctionalInterface
    public interface Resolver {
        /**
         * Resolves a pointer position. The position is NaN when the pointer left the chart, so a
         * resolver that marks the hovered point can clear the mark.
         *
         * @param sceneX pointer x in scene coordinates, or NaN
         * @param sceneY pointer y in scene coordinates, or NaN
         * @return the payload, or {@code null} for no tooltip
         */
        Payload at(double sceneX, double sceneY);
    }

    /** react-ui lists five rows of a long tooltip and counts the rest. */
    static final int MAX_ROWS = 10, SHOWN_ROWS = 5;
    private static final String KEY = "openui.chart.hover";
    private static final double OFFSET = 20;

    private static final class State {
        final Tooltip tooltip = new Tooltip();
        Resolver resolver;
        RenderContext ctx;
        Payload current;

        State() {
            tooltip.getStyleClass().add("openui-chart-tooltip-popup");
            // The content draws the panel. The popup itself stays bare.
            tooltip.setStyle("-fx-background-color: transparent; -fx-padding: 0; -fx-effect: null;");
            tooltip.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            tooltip.setAutoHide(false);
            tooltip.setConsumeAutoHidingEvents(false);
        }
    }

    /**
     * Installs or updates the hover of a chart node. Call on every render so the resolver sees
     * the current data and theme.
     *
     * @param target   the node the pointer moves over
     * @param ctx      the render context, for theme tokens
     * @param resolver finds the payload under the pointer, or {@code null} to turn hover off
     */
    public static void install(Node target, RenderContext ctx, Resolver resolver) {
        State state = (State) target.getProperties().get(KEY);
        if (state == null) {
            State created = new State();
            target.getProperties().put(KEY, created);
            target.addEventFilter(MouseEvent.MOUSE_MOVED, e -> move(target, e.getSceneX(), e.getSceneY(), e.getScreenX(), e.getScreenY()));
            target.addEventHandler(MouseEvent.MOUSE_EXITED, e -> clear(target));
            target.sceneProperty().addListener((obs, was, now) -> {
                if (now == null) clear(target);
            });
            state = created;
        }
        state.resolver = resolver;
        state.ctx = ctx;
        if (resolver == null) clear(target);
    }

    /**
     * Resolves a pointer position as a mouse move would and returns what the tooltip shows.
     *
     * @param target the chart node given to {@link #install}
     * @param sceneX pointer x in scene coordinates
     * @param sceneY pointer y in scene coordinates
     * @return the payload, or {@code null} if nothing is under the pointer
     */
    public static Payload hover(Node target, double sceneX, double sceneY) {
        Scene scene = target.getScene();
        Window window = scene == null ? null : scene.getWindow();
        double screenX = window == null ? sceneX : window.getX() + scene.getX() + sceneX;
        double screenY = window == null ? sceneY : window.getY() + scene.getY() + sceneY;
        return move(target, sceneX, sceneY, screenX, screenY);
    }

    /**
     * Hides the tooltip, as when the pointer leaves the chart.
     *
     * @param target the chart node
     */
    public static void clear(Node target) {
        State state = (State) target.getProperties().get(KEY);
        if (state == null) return;
        if (state.current != null && state.resolver != null) state.resolver.at(Double.NaN, Double.NaN);
        state.current = null;
        state.tooltip.hide();
    }

    /**
     * The payload shown now.
     *
     * @param target the chart node
     * @return the payload, or {@code null}
     */
    public static Payload current(Node target) {
        State state = (State) target.getProperties().get(KEY);
        return state == null ? null : state.current;
    }

    /**
     * The tooltip of a chart node.
     *
     * @param target the chart node
     * @return the tooltip, or {@code null} before {@link #install}
     */
    public static Tooltip tooltip(Node target) {
        State state = (State) target.getProperties().get(KEY);
        return state == null ? null : state.tooltip;
    }

    private static Payload move(Node target, double sceneX, double sceneY, double screenX, double screenY) {
        State state = (State) target.getProperties().get(KEY);
        if (state == null || state.resolver == null) return null;
        Payload payload = state.resolver.at(sceneX, sceneY);
        if (payload == null) {
            if (state.current != null) {
                state.current = null;
                state.tooltip.hide();
            }
            return null;
        }
        if (!payload.equals(state.current)) {
            state.current = payload;
            VBox panel = content(payload, state.ctx);
            // A popup takes its owner scene's stylesheets on show, not the view's. The panel carries them.
            panel.getStylesheets().setAll(ComponentSupport.collectStylesheets(target));
            state.tooltip.setGraphic(panel);
        }
        Scene scene = target.getScene();
        Window window = scene == null ? null : scene.getWindow();
        if (window == null || !window.isShowing()) return payload;
        if (!state.tooltip.isShowing()) {
            state.tooltip.show(target, screenX + OFFSET, screenY);
        } else {
            state.tooltip.setAnchorX(screenX + OFFSET);
            state.tooltip.setAnchorY(screenY);
        }
        return payload;
    }

    private static String hex(Color color) {
        return String.format("#%02X%02X%02X", Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }

    /**
     * Builds the tooltip panel. It carries the theme tokens itself, since a popup does not
     * inherit them from the view.
     *
     * @param payload what to show
     * @param ctx     the render context, or {@code null}
     * @return the panel
     */
    public static VBox content(Payload payload, RenderContext ctx) {
        VBox panel = new VBox();
        panel.getStyleClass().addAll("openui-fx", "openui-chart-tooltip");
        if (ctx != null && ctx.theme() != null) BoundedDialog.applyTheme(panel, ctx);
        Label heading = new Label(payload.label());
        heading.getStyleClass().add("openui-chart-tooltip-label");
        Region rule = new Region();
        rule.getStyleClass().add("openui-chart-tooltip-rule");
        panel.getChildren().addAll(heading, rule);
        List<Item> items = payload.items();
        boolean truncated = items.size() > MAX_ROWS;
        List<Item> shown = truncated ? items.subList(0, SHOWN_ROWS) : items;
        for (Item item : shown) {
            Region dot = new Region();
            dot.getStyleClass().add("openui-chart-tooltip-dot");
            dot.setStyle("-fx-background-color: " + hex(Objects.requireNonNullElse(item.color(), Color.GRAY)) + ";");
            Label name = new Label(item.name());
            name.getStyleClass().add("openui-chart-tooltip-name");
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            Label value = new Label(item.value());
            value.getStyleClass().add("openui-chart-tooltip-value");
            HBox row = new HBox(dot, name, gap, value);
            row.getStyleClass().add("openui-chart-tooltip-row");
            panel.getChildren().add(row);
        }
        if (truncated) {
            Label more = new Label((items.size() - SHOWN_ROWS) + " more");
            more.getStyleClass().add("openui-chart-tooltip-more");
            panel.getChildren().add(more);
        }
        return panel;
    }
}
