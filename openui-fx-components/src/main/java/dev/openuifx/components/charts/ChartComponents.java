package dev.openuifx.components.charts;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartHover;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.Locale;

/**
 * Registrar and shared data-carrier/helper utilities for all 13 OpenUI Chart components:
 * <ul>
 *   <li>Cartesian 2D ({@link CartesianCharts}): BarChart, LineChart, AreaChart, HorizontalBarChart</li>
 *   <li>Radial / 1D ({@link RadialCharts}): RadarChart, PieChart, RadialChart, SingleStackedBarChart</li>
 *   <li>Scatter ({@link ScatterCharts}): ScatterChart</li>
 *   <li>Data markers: Series, Slice, ScatterSeries, Point</li>
 * </ul>
 */
public final class ChartComponents {

    private ChartComponents() {}

    public static void register(ComponentRegistry registry) {
        CartesianCharts.register(registry);
        RadialCharts.register(registry);
        ScatterCharts.register(registry);

        registry.register("Series", new DataMarkerComponent("Series"));
        registry.register("Slice", new DataMarkerComponent("Slice"));
        registry.register("ScatterSeries", new DataMarkerComponent("ScatterSeries"));
        registry.register("Point", new DataMarkerComponent("Point"));
    }

    // ── Plumbing shared by every chart ───────────────────────────────────────

    /** A chart's outer box, which holds the chart body and its empty-state placeholder. */
    static VBox chartBox() {
        VBox box = new VBox(8);
        box.getStyleClass().add("openui-chart-container");
        return box;
    }

    /** Gives the box and the chart in it the same accessible description. */
    static void describe(Node box, Node chart, String description) {
        AccessibilitySupport.setAccessibleText(box, description);
        AccessibilitySupport.setAccessibleText(chart, description);
    }

    static boolean streaming(RenderContext ctx) {
        return ctx != null && ctx.isStreaming();
    }

    /**
     * Installs a tooltip on {@code target}, or removes it while the chart is empty. The resolver is
     * called only while the pointer is over the target.
     */
    static void hover(Node target, RenderContext ctx, boolean empty, ChartHover.Resolver resolver) {
        if (empty) ChartHover.install(target, ctx, null);
        else ChartHover.install(target, ctx, (sceneX, sceneY) -> Double.isNaN(sceneX) ? null : resolver.at(sceneX, sceneY));
    }

    static double total(List<ChartDataSupport.SliceData> slices) {
        return slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
    }

    // ── Memoization keys ─────────────────────────────────────────────────────

    record ChartInputs(ChartDataSupport.Chart2D data, String variant, String xLabel, String yLabel, double height,
                       List<String> palette, boolean dark, Locale numberLocale) {}

    record CanvasTheme(List<String> palette, boolean dark, Color border, Color muted, Color surface, Color foreground) {
        static CanvasTheme capture(RenderContext ctx) {
            return new CanvasTheme(List.copyOf(ComponentSupport.palette(ctx)), ComponentSupport.isDark(ctx),
                    ComponentSupport.themeBorder(ctx), ComponentSupport.themeMuted(ctx),
                    ComponentSupport.themeSurface(ctx), ComponentSupport.themeForeground(ctx));
        }
    }

    record RadarInputs(ChartDataSupport.Chart2D data, CanvasTheme theme, Locale numberLocale) {}

    record SliceInputs(List<ChartDataSupport.SliceData> slices, String variant, String appearance,
                       CanvasTheme theme, Locale numberLocale) {}

    record ScatterInputs(List<ChartDataSupport.ScatterSeriesData> datasets, String xLabel, String yLabel,
                         List<String> palette, boolean dark) {}

    // ── Data-carrier components: Series, Slice, ScatterSeries, Point ─────────

    public static final class DataMarkerComponent implements FxComponent {
        private final String kind;

        public DataMarkerComponent(String kind) {
            this.kind = kind;
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            Label l = new Label();
            l.setVisible(false);
            l.setManaged(false);
            AccessibilitySupport.markDecorative(l);
            l.getStyleClass().add("openui-chart-data-" + kind.toLowerCase(Locale.ROOT));
            return l;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            return existing instanceof Label;
        }
    }
}
