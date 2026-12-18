package dev.openuifx.components.charts;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ChartHover;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.ScaleToWidthPane;
import dev.openuifx.components.support.PlotterMotion;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.chart.PieChart;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Radial and 1D proportion charts: RadarChart, PieChart (pie/donut, circular/semiCircular),
 * RadialChart, and SingleStackedBarChart.
 */
public final class RadialCharts {

    private RadialCharts() {}

    public static void register(ComponentRegistry registry) {
        registry.register("RadarChart", new RadarChartComponent());
        registry.register("PieChart", new PieChartComponent());
        registry.register("RadialChart", new RadialChartComponent());
        registry.register("SingleStackedBarChart", new SingleStackedBarChartComponent());
    }

    // ── RadarChart ───────────────────────────────────────────────────────────

    public static final class RadarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            Canvas canvas = new Canvas(380, 260);
            ScaleToWidthPane holder = new ScaleToWidthPane(canvas);
            FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
            VBox body = new VBox(6, holder, legend);
            body.setAlignment(Pos.CENTER);

            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(260);

            box.getChildren().addAll(body, empty);
            box.getProperties().put("openui.radar.canvas", canvas);
            box.getProperties().put("openui.radar.legend", legend);
            box.getProperties().put("openui.radar.body", body);
            box.getProperties().put("openui.radar.empty", empty);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.radar.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.radar.legend");
            VBox body = (VBox) box.getProperties().get("openui.radar.body");
            StackPane empty = (StackPane) box.getProperties().get("openui.radar.empty");
            if (canvas == null || legend == null) return false;

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            boolean isEmpty = data.labels().size() < 3 || !data.hasSamples();
            ChartDataSupport.setEmptyState(empty, body, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ChartComponents.RadarInputs(data,
                        ChartComponents.CanvasTheme.capture(ctx), Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(canvas.getProperties().get(ChartComponents.RadarInputs.class))) {
                    canvas.getProperties().put(ChartComponents.RadarInputs.class, inputs);
                    canvas.setHeight(radarHeight(canvas.getWidth(), data.labels().size()));
                    drawRadar(canvas, data, ctx);
                    List<String> names = data.series().stream().map(ChartDataSupport.SeriesData::category).toList();
                    ChartDataSupport.updateLegend(legend, names, ctx, true);
                }
            }
            if (isEmpty) ChartHover.install(canvas, ctx, null);
            else ChartHover.install(canvas, ctx, (sceneX, sceneY) -> Double.isNaN(sceneX) ? null
                    : CartesianCharts.categoryPayload(data, radarAxisAt(canvas, data.labels().size(), sceneX, sceneY), ctx));
            String desc = ChartDataSupport.describe2D(
                    "Radar chart", data, null, null, ctx != null && ctx.isStreaming());
            canvas.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(canvas, desc);
            return true;
        }

        private void drawRadar(Canvas canvas, ChartDataSupport.Chart2D data, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);

            List<String> labels = data.labels();
            int n = labels.size();
            if (n < 3) return;

            double maxVal = 1.0;
            for (ChartDataSupport.SeriesData s : data.series()) {
                for (Double v : s.values()) {
                    if (v != null && v > maxVal) maxVal = v;
                }
            }

            double cx = radarCenterX(w);
            double cy = radarCenterY(w, n);
            double radius = radarRadius(w);
            Color gridColor = ComponentSupport.themeBorder(ctx);
            Color textColor = ComponentSupport.themeMuted(ctx);
            Color surfaceColor = ComponentSupport.themeSurface(ctx);

            int rings = 4;
            gc.setStroke(gridColor);
            gc.setLineWidth(0.85);
            for (int r = 1; r <= rings; r++) {
                double rad = radius * r / rings;
                double[] xs = new double[n];
                double[] ys = new double[n];
                for (int i = 0; i < n; i++) {
                    double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                    xs[i] = cx + Math.cos(angle) * rad;
                    ys[i] = cy + Math.sin(angle) * rad;
                }
                if (r < rings) gc.setLineDashes(2, 3);
                else gc.setLineDashes();
                gc.strokePolygon(xs, ys, n);
            }

            gc.setLineDashes(2, 3);
            gc.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.MEDIUM, 10.5));
            gc.setFill(textColor);
            for (int i = 0; i < n; i++) {
                double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                double cos = Math.cos(angle);
                double sin = Math.sin(angle);
                double ex = cx + cos * radius;
                double ey = cy + sin * radius;
                gc.strokeLine(cx, cy, ex, ey);

                double pad = 14.0;
                double lx = cx + cos * (radius + pad);
                double ly = cy + sin * (radius + pad);
                if (cos > 0.22) {
                    gc.setTextAlign(TextAlignment.LEFT);
                    ly += 3.5;
                } else if (cos < -0.22) {
                    gc.setTextAlign(TextAlignment.RIGHT);
                    ly += 3.5;
                } else {
                    gc.setTextAlign(TextAlignment.CENTER);
                    ly += (sin < 0 ? -2.0 : 10.0);
                }
                gc.fillText(labels.get(i), lx, ly);
            }
            gc.setLineDashes();

            for (int si = 0; si < data.series().size(); si++) {
                ChartDataSupport.SeriesData s = data.series().get(si);
                Color color = ComponentSupport.paletteColor(ctx, si);
                double[] xs = new double[n];
                double[] ys = new double[n];
                boolean[] present = new boolean[n];
                for (int i = 0; i < n; i++) {
                    Double raw = i < s.values().size() ? s.values().get(i) : null;
                    present[i] = raw != null && Double.isFinite(raw);
                    double val = present[i] ? raw : 0.0;
                    double frac = Math.max(0.0, Math.min(1.0, val / maxVal));
                    double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                    xs[i] = cx + Math.cos(angle) * (radius * frac);
                    ys[i] = cy + Math.sin(angle) * (radius * frac);
                }
                gc.setStroke(color);
                gc.setLineWidth(1.5);
                List<int[]> runs = presentRuns(present);
                if (runs == null) {
                    gc.setFill(color.deriveColor(0, 1, 1, 0.13));
                    gc.fillPolygon(xs, ys, n);
                    gc.strokePolygon(xs, ys, n);
                } else {
                    // A missing axis is a gap, as upstream draws it: each run of present axes is an
                    // open line with its fill wedged from the centre, and no point sits at zero.
                    for (int[] run : runs) {
                        if (run.length < 2) continue;
                        double[] rx = new double[run.length];
                        double[] ry = new double[run.length];
                        double[] fx = new double[run.length + 1];
                        double[] fy = new double[run.length + 1];
                        fx[0] = cx;
                        fy[0] = cy;
                        for (int k = 0; k < run.length; k++) {
                            rx[k] = fx[k + 1] = xs[run[k]];
                            ry[k] = fy[k + 1] = ys[run[k]];
                        }
                        gc.setFill(color.deriveColor(0, 1, 1, 0.13));
                        gc.fillPolygon(fx, fy, fx.length);
                        gc.strokePolyline(rx, ry, rx.length);
                    }
                }

                double sq = 6.0;
                for (int i = 0; i < n; i++) {
                    if (!present[i]) continue;
                    gc.setFill(surfaceColor);
                    gc.fillRect(xs[i] - sq / 2.0, ys[i] - sq / 2.0, sq, sq);
                    gc.setStroke(color);
                    gc.setLineWidth(1.5);
                    gc.strokeRect(xs[i] - sq / 2.0, ys[i] - sq / 2.0, sq, sq);
                }
            }
        }
    }

    /** Space kept above and below the web and its labels. */
    private static final double RADAR_PAD = 6;
    /** How far an axis label sits beyond the end of its axis. */
    private static final double RADAR_LABEL_GAP = 14;

    static double radarCenterX(double w) { return w / 2.0; }
    static double radarRadius(double w) { return Math.min(w * 0.27, 88.4); }

    /** How far the top axis label reaches above the centre. */
    private static double radarTop(double radius) { return radius + RADAR_LABEL_GAP + 12; }

    /**
     * How far the web and its labels reach below the centre. With an odd number of axes no axis
     * points straight down, so the web ends higher than its top.
     */
    private static double radarBottom(double radius, int n) {
        double lowest = 0;
        double lowestCos = 1;
        for (int i = 0; i < n; i++) {
            double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
            if (Math.sin(angle) > lowest + 1e-9) {
                lowest = Math.sin(angle);
                lowestCos = Math.cos(angle);
            }
        }
        // drawRadar puts a label under its axis 10 px lower when it is centred, 3.5 px when beside it.
        double label = lowest * (radius + RADAR_LABEL_GAP) + (Math.abs(lowestCos) <= 0.22 ? 13 : 7);
        return Math.max(lowest * radius + 4, label);
    }

    /** The canvas height that fits the web of {@code n} axes and its labels, with no band left over. */
    static double radarHeight(double w, int n) {
        double radius = radarRadius(w);
        return Math.ceil(2 * RADAR_PAD + radarTop(radius) + radarBottom(radius, n));
    }

    static double radarCenterY(double w, int n) { return RADAR_PAD + radarTop(radarRadius(w)); }

    /** The axis nearest the pointer's angle, within the web and its labels, or -1. */
    static int radarAxisAt(Canvas canvas, int n, double sceneX, double sceneY) {
        if (n < 3) return -1;
        Point2D p = canvas.sceneToLocal(sceneX, sceneY);
        if (p == null) return -1;
        double w = canvas.getWidth();
        double dx = p.getX() - radarCenterX(w), dy = p.getY() - radarCenterY(w, n);
        if (Math.hypot(dx, dy) > radarRadius(w) + RADAR_LABEL_GAP) return -1;
        double angle = Math.atan2(dy, dx);
        int nearest = -1;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            double axis = -Math.PI / 2 + (2 * Math.PI * i / n);
            double diff = Math.abs(Math.IEEEremainder(angle - axis, 2 * Math.PI));
            if (diff < best) {
                best = diff;
                nearest = i;
            }
        }
        return nearest;
    }

    /** A slice's tooltip: its label, then its value as react-ui's {@code format: "number"} shows it. */
    static ChartHover.Payload slicePayload(List<ChartDataSupport.SliceData> slices, int index, RenderContext ctx) {
        if (index < 0 || index >= slices.size()) return null;
        var slice = slices.get(index);
        return new ChartHover.Payload(slice.category(), List.of(new ChartHover.Item(slice.category(),
                ChartFormat.tooltip(slice.value()), ComponentSupport.paletteColor(ctx, index))));
    }

    /**
     * Runs of present axes in drawing order, or null when every axis has a value. Like upstream's
     * radarPresentRuns, it starts after the first missing axis so no run wraps around.
     */
    static List<int[]> presentRuns(boolean[] present) {
        int n = present.length;
        int firstMissing = -1;
        for (int i = 0; i < n; i++) {
            if (!present[i]) {
                firstMissing = i;
                break;
            }
        }
        if (firstMissing < 0) return null;
        List<int[]> runs = new ArrayList<>();
        List<Integer> run = new ArrayList<>();
        for (int step = 1; step <= n; step++) {
            int i = (firstMissing + step) % n;
            if (present[i]) {
                run.add(i);
            } else if (!run.isEmpty()) {
                runs.add(run.stream().mapToInt(Integer::intValue).toArray());
                run.clear();
            }
        }
        if (!run.isEmpty()) runs.add(run.stream().mapToInt(Integer::intValue).toArray());
        return runs;
    }

    // ── PieChart (FX PieChart + Canvas for donut/semiCircular) ───────────────

    public static final class PieChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(250);
            box.getChildren().addAll(empty);
            box.getProperties().put("openui.pie.empty", empty);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        // Preserve the keyed container when a donut variant arrives after the data.
        private void installBody(VBox box, boolean useNativePie, String appearance, RenderContext ctx) {
            Node previous = (Node) box.getProperties().remove("openui.pie.body");
            if (previous != null) box.getChildren().remove(previous);
            box.getProperties().remove("openui.pie.fxchart");
            box.getProperties().remove("openui.pie.canvas");
            box.getProperties().remove("openui.pie.legend");
            box.getProperties().put("openui.pie.native", useNativePie);
            if (useNativePie) {
                PieChart chart = new PieChart();
                chart.setAnimated(false);
                chart.setLabelsVisible(true);
                chart.setPrefHeight(250);
                chart.getStyleClass().add("openui-chart");
                box.getChildren().add(0, chart);
                box.getProperties().put("openui.pie.fxchart", chart);
                box.getProperties().put("openui.pie.body", chart);
            } else {
                Canvas canvas = new Canvas(300, "semicircular".equals(appearance) ? 175 : 220);
                FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
                VBox body = new VBox(8, new ScaleToWidthPane(canvas), legend);
                body.setAlignment(Pos.CENTER);
                box.getChildren().add(0, body);
                box.getProperties().put("openui.pie.canvas", canvas);
                box.getProperties().put("openui.pie.legend", legend);
                box.getProperties().put("openui.pie.body", body);
            }
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "pie").toLowerCase(Locale.ROOT);
            String appearance = ComponentSupport.str(node.props(), "appearance", "circular").toLowerCase(Locale.ROOT);
            boolean wantNative = "pie".equals(variant) && "circular".equals(appearance);
            if (!Objects.equals(box.getProperties().get("openui.pie.native"), wantNative)) {
                installBody(box, wantNative, appearance, ctx);
            }

            Node body = (Node) box.getProperties().get("openui.pie.body");
            StackPane empty = (StackPane) box.getProperties().get("openui.pie.empty");

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            boolean isEmpty = slices.isEmpty() || total <= 0;

            ChartDataSupport.setEmptyState(empty, body, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ChartComponents.SliceInputs(slices, variant, appearance,
                        ChartComponents.CanvasTheme.capture(ctx), Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(body.getProperties().get(ChartComponents.SliceInputs.class))) {
                    body.getProperties().put(ChartComponents.SliceInputs.class, inputs);
                    if (wantNative) {
                        PieChart chart = (PieChart) box.getProperties().get("openui.pie.fxchart");
                        ObservableList<PieChart.Data> fxData = FXCollections.observableArrayList();
                        for (ChartDataSupport.SliceData s : slices) {
                            fxData.add(new PieChart.Data(s.category(), s.value()));
                        }
                        chart.setData(fxData);
                        ChartDataSupport.applySeriesColorsToChart(chart, ctx);
                    } else {
                        Canvas canvas = (Canvas) box.getProperties().get("openui.pie.canvas");
                        FlowPane legend = (FlowPane) box.getProperties().get("openui.pie.legend");
                        boolean isDonut = "donut".equals(variant);
                        boolean isSemi = "semicircular".equals(appearance);
                        double targetH = isSemi ? 175 : 220;
                        if (canvas.getHeight() != targetH) canvas.setHeight(targetH);
                        drawPieCanvas(canvas, slices, isDonut, isSemi, ctx);

                        List<String> legendNames = new ArrayList<>(slices.size());
                        for (ChartDataSupport.SliceData s : slices) {
                            String pct = String.format(" (%.0f%%)", (s.value() / total) * 100.0);
                            legendNames.add(s.category() + pct);
                        }
                        ChartDataSupport.updateLegend(legend, legendNames, ctx, false);
                    }
                }
            }
            Node hoverTarget = wantNative ? (Node) box.getProperties().get("openui.pie.fxchart")
                    : (Node) box.getProperties().get("openui.pie.canvas");
            boolean donut = "donut".equals(variant), semi = "semicircular".equals(appearance);
            if (isEmpty) ChartHover.install(hoverTarget, ctx, null);
            else ChartHover.install(hoverTarget, ctx, (sceneX, sceneY) -> Double.isNaN(sceneX) ? null
                    : slicePayload(slices, hoverTarget instanceof PieChart chart ? nativeSliceAt(chart, sceneX, sceneY)
                            : pieSliceAt((Canvas) hoverTarget, slices, donut, semi, sceneX, sceneY), ctx));
            String chartLabel = "donut".equals(variant) ? "Donut chart" : "Pie chart";
            String desc = ChartDataSupport.describe1D(chartLabel, slices, true, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            if (wantNative) {
                PieChart chart = (PieChart) box.getProperties().get("openui.pie.fxchart");
                AccessibilitySupport.setAccessibleText(chart, desc);
            } else {
                Canvas canvas = (Canvas) box.getProperties().get("openui.pie.canvas");
                canvas.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
                AccessibilitySupport.setAccessibleText(canvas, desc);
            }
            return true;
        }

        static final double DONUT_HOLE = 0.58;

        static double pieDiameter(double w, double h, boolean semi) {
            return semi ? Math.min(w - 28, (h - 20) * 2) : Math.min(w, h) - 24;
        }

        static double pieTop(double h, double diameter, boolean semi) {
            return semi ? (h - diameter / 2.0 - 10) : (h - diameter) / 2.0;
        }

        /** The slice of a canvas pie or donut under the pointer, or -1. */
        static int pieSliceAt(Canvas canvas, List<ChartDataSupport.SliceData> slices, boolean donut, boolean semi,
                              double sceneX, double sceneY) {
            Point2D p = canvas.sceneToLocal(sceneX, sceneY);
            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            if (p == null || total <= 0) return -1;
            double w = canvas.getWidth(), h = canvas.getHeight();
            double diameter = pieDiameter(w, h, semi);
            double cx = w / 2.0, cy = pieTop(h, diameter, semi) + diameter / 2.0;
            double dx = p.getX() - cx, dy = cy - p.getY();
            double distance = Math.hypot(dx, dy);
            if (distance > diameter / 2.0 || (donut && distance < diameter * DONUT_HOLE / 2.0)) return -1;
            double totalSweep = semi ? 180.0 : 360.0;
            double start = semi ? 180.0 : 90.0;
            double angle = Math.toDegrees(Math.atan2(dy, dx));
            // Slices run clockwise from the start angle.
            double offset = ((start - angle) % 360 + 360) % 360;
            if (offset > totalSweep) return -1;
            double at = 0;
            for (int i = 0; i < slices.size(); i++) {
                at += slices.get(i).value() / total * totalSweep;
                if (offset <= at) return i;
            }
            return slices.size() - 1;
        }

        /** The slice of a JavaFX pie under the pointer, or -1. */
        static int nativeSliceAt(PieChart chart, double sceneX, double sceneY) {
            var data = chart.getData();
            for (int i = 0; i < data.size(); i++) {
                Node slice = data.get(i).getNode();
                if (slice == null) continue;
                Point2D p = slice.sceneToLocal(sceneX, sceneY);
                if (p != null && slice.contains(p)) return i;
            }
            return -1;
        }

        private void drawPieCanvas(Canvas canvas, List<ChartDataSupport.SliceData> slices,
                                   boolean donut, boolean semi, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);

            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            if (slices.isEmpty() || total <= 0) return;

            double diameter = pieDiameter(w, h, semi);
            double x = (w - diameter) / 2.0;
            double y = pieTop(h, diameter, semi);
            double cx = w / 2.0;
            double cy = y + diameter / 2.0;
            double r = diameter / 2.0;
            double totalSweep = semi ? 180.0 : 360.0;
            double startAngle = semi ? 180.0 : 90.0;
            Color surface = ComponentSupport.themeSurface(ctx);

            for (int i = 0; i < slices.size(); i++) {
                double sweep = (slices.get(i).value() / total) * totalSweep;
                gc.setFill(ComponentSupport.paletteColor(ctx, i));
                gc.fillArc(x, y, diameter, diameter, startAngle, -sweep, ArcType.ROUND);
                startAngle -= sweep;
            }

            gc.setStroke(surface);
            gc.setLineWidth(1.5);
            double divAngle = semi ? 180.0 : 90.0;
            for (int i = 0; i < slices.size(); i++) {
                double rad = Math.toRadians(divAngle);
                gc.strokeLine(cx, cy, cx + Math.cos(rad) * (r + 1), cy - Math.sin(rad) * (r + 1));
                divAngle -= (slices.get(i).value() / total) * totalSweep;
            }

            if (donut) {
                double hole = diameter * DONUT_HOLE;
                double hx = (w - hole) / 2.0;
                double hy = y + (diameter - hole) / 2.0;
                gc.setFill(surface);
                gc.fillOval(hx, hy, hole, hole);

                gc.setStroke(ComponentSupport.themeBorder(ctx));
                gc.setLineWidth(0.75);
                gc.strokeOval(hx, hy, hole, hole);

                gc.setFill(ComponentSupport.themeForeground(ctx));
                gc.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.BOLD, 18));
                gc.setTextAlign(TextAlignment.CENTER);
                double textY = semi ? (h - 24) : (h / 2.0 + 3);
                gc.fillText(ComponentSupport.formatNumber(total), w / 2.0, textY);

                gc.setFill(ComponentSupport.themeMuted(ctx));
                gc.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.MEDIUM, 10));
                gc.fillText("TOTAL", w / 2.0, textY + 15);
            }
        }
    }

    // ── RadialChart ──────────────────────────────────────────────────────────

    public static final class RadialChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            Canvas canvas = new Canvas(280, 220);
            FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
            VBox body = new VBox(8, new ScaleToWidthPane(canvas), legend);
            body.setAlignment(Pos.CENTER);

            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(220);

            box.getChildren().addAll(body, empty);
            box.getProperties().put("openui.radial.canvas", canvas);
            box.getProperties().put("openui.radial.legend", legend);
            box.getProperties().put("openui.radial.body", body);
            box.getProperties().put("openui.radial.empty", empty);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.radial.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.radial.legend");
            VBox body = (VBox) box.getProperties().get("openui.radial.body");
            StackPane empty = (StackPane) box.getProperties().get("openui.radial.empty");
            if (canvas == null || legend == null) return false;

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            boolean isEmpty = slices.isEmpty();
            ChartDataSupport.setEmptyState(empty, body, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ChartComponents.SliceInputs(slices, "radial", "",
                        ChartComponents.CanvasTheme.capture(ctx), Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(canvas.getProperties().get(ChartComponents.SliceInputs.class))) {
                    canvas.getProperties().put(ChartComponents.SliceInputs.class, inputs);
                    drawRadial(canvas, slices, ctx);
                    List<String> names = slices.stream()
                            .map(s -> s.category() + ": " + ComponentSupport.formatNumber(s.value()))
                            .toList();
                    ChartDataSupport.updateLegend(legend, names, ctx, false);
                }
            }
            if (isEmpty) ChartHover.install(canvas, ctx, null);
            else ChartHover.install(canvas, ctx, (sceneX, sceneY) -> Double.isNaN(sceneX) ? null
                    : slicePayload(slices, radialBandAt(canvas, slices.size(), sceneX, sceneY), ctx));
            String desc = ChartDataSupport.describe1D("Radial chart", slices, false, ctx != null && ctx.isStreaming());
            canvas.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(canvas, desc);
            return true;
        }

        static double radialBand(double maxRadius, int count) {
            return Math.max(9, (maxRadius * 0.72) / Math.max(1, count));
        }

        /** The ring under the pointer, or -1. Each ring owns its band, track included. */
        static int radialBandAt(Canvas canvas, int slices, double sceneX, double sceneY) {
            Point2D p = canvas.sceneToLocal(sceneX, sceneY);
            if (p == null) return -1;
            double w = canvas.getWidth(), h = canvas.getHeight();
            double maxRadius = Math.min(w, h) * 0.42;
            int count = Math.min(slices, 6);
            double band = radialBand(maxRadius, count);
            double distance = Math.hypot(p.getX() - w / 2.0, p.getY() - h / 2.0);
            for (int i = 0; i < count; i++) {
                double r = maxRadius - i * band;
                if (r < 12) break;
                if (Math.abs(distance - r) <= band / 2.0) return i;
            }
            return -1;
        }

        private void drawRadial(Canvas canvas, List<ChartDataSupport.SliceData> slices, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);
            if (slices.isEmpty()) return;

            double maxVal = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).max().orElse(1.0);
            if (maxVal <= 0) maxVal = 1.0;

            double cx = w / 2.0;
            double cy = h / 2.0;
            double maxRadius = Math.min(w, h) * 0.42;
            int count = Math.min(slices.size(), 6);
            double bandWidth = radialBand(maxRadius, count);
            double strokeW = Math.max(5.5, bandWidth * 0.58);

            gc.setLineCap(StrokeLineCap.BUTT);
            gc.setLineWidth(strokeW);

            Color trackColor = ComponentSupport.themeBorder(ctx);
            for (int i = 0; i < count; i++) {
                double r = maxRadius - i * bandWidth;
                if (r < 12) break;
                gc.setStroke(trackColor.deriveColor(0, 1, 1, 0.55));
                gc.strokeArc(cx - r, cy - r, r * 2, r * 2, 90, -270, ArcType.OPEN);

                double sweep = (slices.get(i).value() / maxVal) * 270.0;
                gc.setStroke(ComponentSupport.paletteColor(ctx, i));
                gc.strokeArc(cx - r, cy - r, r * 2, r * 2, 90, -sweep, ArcType.OPEN);
            }

            double innerR = Math.max(10, maxRadius - (count - 1) * bandWidth - strokeW * 0.7);
            gc.setStroke(ComponentSupport.themeMuted(ctx));
            gc.setLineWidth(1.0);
            gc.strokeLine(cx, cy - maxRadius - strokeW * 0.7, cx, cy - innerR);
        }
    }

    // ── SingleStackedBarChart ────────────────────────────────────────────────

    public static final class SingleStackedBarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");

            Pane barHost = new Pane();
            barHost.setPrefHeight(30);
            barHost.setMinHeight(30);
            Canvas canvas = new Canvas(420, 30);
            barHost.getChildren().add(canvas);
            barHost.widthProperty().addListener((obs, o, n) -> {
                if (n.doubleValue() > 40) {
                    canvas.setWidth(n.doubleValue());
                    Object last = box.getProperties().get("openui.ssb.last");
                    Object lastCtx = box.getProperties().get("openui.ssb.ctx");
                    if (last instanceof List<?> l && lastCtx instanceof RenderContext rc) {
                        @SuppressWarnings("unchecked")
                        List<ChartDataSupport.SliceData> sl = (List<ChartDataSupport.SliceData>) l;
                        drawStackedBar(canvas, sl, rc);
                    }
                }
            });

            FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
            VBox body = new VBox(8, barHost, legend);
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(70);

            box.getChildren().addAll(body, empty);
            box.getProperties().put("openui.ssb.canvas", canvas);
            box.getProperties().put("openui.ssb.legend", legend);
            box.getProperties().put("openui.ssb.body", body);
            box.getProperties().put("openui.ssb.empty", empty);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.ssb.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.ssb.legend");
            VBox body = (VBox) box.getProperties().get("openui.ssb.body");
            StackPane empty = (StackPane) box.getProperties().get("openui.ssb.empty");
            if (canvas == null || legend == null) return false;

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            boolean isEmpty = slices.isEmpty() || total <= 0;

            box.getProperties().put("openui.ssb.last", slices);
            box.getProperties().put("openui.ssb.ctx", ctx);
            ChartDataSupport.setEmptyState(empty, body, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ChartComponents.SliceInputs(slices, "ssb", Double.toString(canvas.getWidth()),
                        ChartComponents.CanvasTheme.capture(ctx),
                        Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(canvas.getProperties().get(ChartComponents.SliceInputs.class))) {
                    canvas.getProperties().put(ChartComponents.SliceInputs.class, inputs);
                    drawStackedBar(canvas, slices, ctx);
                    List<String> names = slices.stream()
                            .map(s -> s.category() + String.format(" %.0f%%", (s.value() / total) * 100.0))
                            .toList();
                    ChartDataSupport.updateLegend(legend, names, ctx, false);
                }
            }
            if (isEmpty) ChartHover.install(canvas, ctx, null);
            else ChartHover.install(canvas, ctx, (sceneX, sceneY) -> Double.isNaN(sceneX) ? null
                    : segmentPayload(slices, segmentAt(canvas, slices, sceneX, sceneY), ctx));
            String desc = ChartDataSupport.describe1D("Stacked bar chart", slices, true, ctx != null && ctx.isStreaming());
            canvas.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(canvas, desc);
            return true;
        }

        /** The segment under the pointer, or -1. */
        static int segmentAt(Canvas canvas, List<ChartDataSupport.SliceData> slices, double sceneX, double sceneY) {
            Point2D p = canvas.sceneToLocal(sceneX, sceneY);
            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            if (p == null || total <= 0 || p.getX() < 0 || p.getY() < 0
                    || p.getX() > canvas.getWidth() || p.getY() > canvas.getHeight()) return -1;
            double x = 0;
            for (int i = 0; i < slices.size(); i++) {
                x += slices.get(i).value() / total * canvas.getWidth();
                if (p.getX() <= x) return i;
            }
            return slices.size() - 1;
        }

        /** react-ui's SegmentedBar tooltip: the segment, its value and its share. */
        static ChartHover.Payload segmentPayload(List<ChartDataSupport.SliceData> slices, int index, RenderContext ctx) {
            if (index < 0 || index >= slices.size()) return null;
            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            var slice = slices.get(index);
            var color = ComponentSupport.paletteColor(ctx, index);
            return new ChartHover.Payload(slice.category(), List.of(
                    new ChartHover.Item("Value", ChartFormat.abbreviate(slice.value()), color),
                    new ChartHover.Item("Percentage", ChartFormat.percent(slice.value(), total), color)));
        }

        private void drawStackedBar(Canvas canvas, List<ChartDataSupport.SliceData> slices, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);

            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            if (slices.isEmpty() || total <= 0) return;

            double barH = 24;
            double y = (h - barH) / 2.0;
            double x = 0;

            for (int i = 0; i < slices.size(); i++) {
                double segW = (slices.get(i).value() / total) * w;
                if (segW < 1) {
                    x += segW;
                    continue;
                }
                Color fill = ComponentSupport.paletteColor(ctx, i);
                gc.setFill(fill);
                double drawW = (i == slices.size() - 1) ? Math.max(1, w - x) : Math.max(1, segW - 1.5);
                gc.fillRect(x, y, drawW, barH);
                if (segW > 38) {
                    gc.setFill(ChartDataSupport.contrastInkFor(fill));
                    gc.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.BOLD, 10.5));
                    gc.setTextAlign(TextAlignment.CENTER);
                    gc.fillText(String.format("%.0f%%", (slices.get(i).value() / total) * 100.0),
                            x + drawW / 2.0, y + 16);
                }
                x += segW;
            }
        }
    }
}
