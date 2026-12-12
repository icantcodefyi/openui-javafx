package dev.openuifx.components.charts;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.ScatterChart;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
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
import java.util.Objects;

/**
 * All 13 OpenUI Chart components:
 * 2D: BarChart, LineChart, AreaChart, RadarChart, HorizontalBarChart, Series
 * 1D: PieChart, RadialChart, SingleStackedBarChart, Slice
 * Scatter: ScatterChart, ScatterSeries, Point
 */
public final class ChartComponents {

    private ChartComponents() {}

    public static void register(ComponentRegistry registry) {
        // 2D Charts
        registry.register("BarChart", new BarChartComponent());
        registry.register("LineChart", new LineChartComponent());
        registry.register("AreaChart", new AreaChartComponent());
        registry.register("RadarChart", new RadarChartComponent());
        registry.register("HorizontalBarChart", new HorizontalBarChartComponent());
        registry.register("Series", new DataMarkerComponent("Series"));
        // 1D Charts
        registry.register("PieChart", new PieChartComponent());
        registry.register("RadialChart", new RadialChartComponent());
        registry.register("SingleStackedBarChart", new SingleStackedBarChartComponent());
        registry.register("Slice", new DataMarkerComponent("Slice"));
        // Scatter Charts
        registry.register("ScatterChart", new ScatterChartComponent());
        registry.register("ScatterSeries", new DataMarkerComponent("ScatterSeries"));
        registry.register("Point", new DataMarkerComponent("Point"));
    }

    // ── Shared helper for XYChart population ─────────────────────────────────

    private static void populateCategoryNumberChart(
            XYChart<String, Number> chart,
            ChartDataSupport.Chart2D data,
            String xLabel,
            String yLabel,
            double height,
            RenderContext ctx,
            boolean stepMode
    ) {
        CategoryAxis xAxis = (CategoryAxis) chart.getXAxis();
        NumberAxis yAxis = (NumberAxis) chart.getYAxis();
        xAxis.setLabel(xLabel != null && !xLabel.isBlank() ? xLabel : null);
        yAxis.setLabel(yLabel != null && !yLabel.isBlank() ? yLabel : null);

        List<String> categories = data.labels();
        if (!Objects.equals(new ArrayList<>(xAxis.getCategories()), categories)) {
            xAxis.setCategories(FXCollections.observableArrayList(categories));
        }

        ObservableList<XYChart.Series<String, Number>> fxSeriesList = FXCollections.observableArrayList();
        for (ChartDataSupport.SeriesData s : data.series()) {
            XYChart.Series<String, Number> fxSeries = new XYChart.Series<>();
            fxSeries.setName(s.category());
            for (int i = 0; i < categories.size() && i < s.values().size(); i++) {
                Double v = s.values().get(i);
                if (v != null) {
                    fxSeries.getData().add(new XYChart.Data<>(categories.get(i), v));
                }
            }
            fxSeriesList.add(fxSeries);
        }

        chart.setData(fxSeriesList);
        chart.setPrefHeight(height > 0 ? height : 280);
        chart.setMinHeight(Math.min(200, height > 0 ? height : 280));
        ChartDataSupport.applySeriesColorsToChart(chart, ctx);
    }

    // ── 34. BarChart ─────────────────────────────────────────────────────────

    public static final class BarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-chart-container");
            String variant = ComponentSupport.str(node.props(), "variant", "grouped");
            XYChart<String, Number> chart = buildBarChart(variant);
            box.getChildren().add(chart);
            box.getProperties().put("openui.bar.variant", variant.toLowerCase());
            box.getProperties().put("openui.bar.chart", chart);
            update(box, node, ctx);
            return box;
        }

        private XYChart<String, Number> buildBarChart(String variant) {
            CategoryAxis x = new CategoryAxis();
            NumberAxis y = new NumberAxis();
            XYChart<String, Number> chart = "stacked".equalsIgnoreCase(variant)
                    ? new StackedBarChart<>(x, y)
                    : new BarChart<>(x, y);
            chart.setAnimated(false);
            chart.getStyleClass().add("openui-chart");
            return chart;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "grouped").toLowerCase();
            if (!Objects.equals(box.getProperties().get("openui.bar.variant"), variant)) {
                return false;
            }
            XYChart<String, Number> chart = (XYChart<String, Number>) box.getProperties().get("openui.bar.chart");
            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            populateCategoryNumberChart(
                    chart, data,
                    ComponentSupport.strOrNull(node.props(), "xLabel"),
                    ComponentSupport.strOrNull(node.props(), "yLabel"),
                    ComponentSupport.num(node.props(), "height", 280),
                    ctx, false
            );
            return true;
        }
    }

    // ── 35. LineChart ────────────────────────────────────────────────────────

    public static final class LineChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-chart-container");
            LineChart<String, Number> chart = new LineChart<>(new CategoryAxis(), new NumberAxis());
            chart.setAnimated(false);
            chart.setCreateSymbols(true);
            chart.getStyleClass().add("openui-chart");
            box.getChildren().add(chart);
            box.getProperties().put("openui.line.chart", chart);
            update(box, node, ctx);
            return box;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            LineChart<String, Number> chart = (LineChart<String, Number>) box.getProperties().get("openui.line.chart");
            if (chart == null) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "linear");
            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            populateCategoryNumberChart(
                    chart, data,
                    ComponentSupport.strOrNull(node.props(), "xLabel"),
                    ComponentSupport.strOrNull(node.props(), "yLabel"),
                    ComponentSupport.num(node.props(), "height", 280),
                    ctx, "step".equalsIgnoreCase(variant)
            );
            return true;
        }
    }

    // ── 36. AreaChart ────────────────────────────────────────────────────────

    public static final class AreaChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-chart-container");
            AreaChart<String, Number> chart = new AreaChart<>(new CategoryAxis(), new NumberAxis());
            chart.setAnimated(false);
            chart.setCreateSymbols(false);
            chart.getStyleClass().add("openui-chart");
            box.getChildren().add(chart);
            box.getProperties().put("openui.area.chart", chart);
            update(box, node, ctx);
            return box;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            AreaChart<String, Number> chart = (AreaChart<String, Number>) box.getProperties().get("openui.area.chart");
            if (chart == null) return false;
            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            populateCategoryNumberChart(
                    chart, data,
                    ComponentSupport.strOrNull(node.props(), "xLabel"),
                    ComponentSupport.strOrNull(node.props(), "yLabel"),
                    ComponentSupport.num(node.props(), "height", 280),
                    ctx, false
            );
            return true;
        }
    }

    // ── 37. HorizontalBarChart ───────────────────────────────────────────────

    public static final class HorizontalBarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-chart-container");
            String variant = ComponentSupport.str(node.props(), "variant", "grouped");
            NumberAxis xAxis = new NumberAxis();
            CategoryAxis yAxis = new CategoryAxis();
            XYChart<Number, String> chart = "stacked".equalsIgnoreCase(variant)
                    ? new StackedBarChart<>(xAxis, yAxis)
                    : new BarChart<>(xAxis, yAxis);
            chart.setAnimated(false);
            chart.getStyleClass().add("openui-chart");
            box.getChildren().add(chart);
            box.getProperties().put("openui.hbar.variant", variant.toLowerCase());
            box.getProperties().put("openui.hbar.chart", chart);
            update(box, node, ctx);
            return box;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "grouped").toLowerCase();
            if (!Objects.equals(box.getProperties().get("openui.hbar.variant"), variant)) {
                return false;
            }
            XYChart<Number, String> chart = (XYChart<Number, String>) box.getProperties().get("openui.hbar.chart");
            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());

            NumberAxis xAxis = (NumberAxis) chart.getXAxis();
            CategoryAxis yAxis = (CategoryAxis) chart.getYAxis();
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            xAxis.setLabel(xl != null && !xl.isBlank() ? xl : null);
            yAxis.setLabel(yl != null && !yl.isBlank() ? yl : null);

            List<String> categories = data.labels();
            if (!Objects.equals(new ArrayList<>(yAxis.getCategories()), categories)) {
                yAxis.setCategories(FXCollections.observableArrayList(categories));
            }

            ObservableList<XYChart.Series<Number, String>> fxSeriesList = FXCollections.observableArrayList();
            for (ChartDataSupport.SeriesData s : data.series()) {
                XYChart.Series<Number, String> fxSeries = new XYChart.Series<>();
                fxSeries.setName(s.category());
                for (int i = 0; i < categories.size() && i < s.values().size(); i++) {
                    Double v = s.values().get(i);
                    if (v != null) {
                        fxSeries.getData().add(new XYChart.Data<>(v, categories.get(i)));
                    }
                }
                fxSeriesList.add(fxSeries);
            }
            chart.setData(fxSeriesList);
            chart.setPrefHeight(Math.max(240, categories.size() * 40 + 80));
            ChartDataSupport.applySeriesColorsToChart(chart, ctx);
            return true;
        }
    }

    // ── 38. RadarChart (Canvas) ──────────────────────────────────────────────

    public static final class RadarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            Canvas canvas = new Canvas(340, 270);
            StackPane holder = new StackPane(canvas);
            holder.setMinHeight(250);
            holder.setPrefHeight(270);
            FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);

            box.getChildren().addAll(holder, legend);
            box.getProperties().put("openui.radar.canvas", canvas);
            box.getProperties().put("openui.radar.legend", legend);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.radar.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.radar.legend");
            if (canvas == null || legend == null) return false;

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            drawRadar(canvas, data, ctx);
            List<String> names = data.series().stream().map(ChartDataSupport.SeriesData::category).toList();
            ChartDataSupport.updateLegend(legend, names, ctx);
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

            double cx = w / 2.0;
            double cy = h / 2.0;
            double radius = Math.min(w, h) * 0.34;
            Color gridColor = ComponentSupport.themeBorder(ctx);
            Color textColor = ComponentSupport.themeMuted(ctx);

            // Concentric polygon web rings
            int rings = 4;
            gc.setStroke(gridColor);
            gc.setLineWidth(1.0);
            for (int r = 1; r <= rings; r++) {
                double rad = radius * r / rings;
                double[] xs = new double[n];
                double[] ys = new double[n];
                for (int i = 0; i < n; i++) {
                    double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                    xs[i] = cx + Math.cos(angle) * rad;
                    ys[i] = cy + Math.sin(angle) * rad;
                }
                gc.strokePolygon(xs, ys, n);
            }

            // Spokes & labels
            gc.setFont(Font.font("System", FontWeight.SEMI_BOLD, 11));
            gc.setFill(textColor);
            gc.setTextAlign(TextAlignment.CENTER);
            for (int i = 0; i < n; i++) {
                double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                double ex = cx + Math.cos(angle) * radius;
                double ey = cy + Math.sin(angle) * radius;
                gc.strokeLine(cx, cy, ex, ey);
                double lx = cx + Math.cos(angle) * (radius + 20);
                double ly = cy + Math.sin(angle) * (radius + 16) + 4;
                gc.fillText(labels.get(i), lx, ly);
            }

            // Series polygons
            for (int si = 0; si < data.series().size(); si++) {
                ChartDataSupport.SeriesData s = data.series().get(si);
                Color color = ComponentSupport.paletteColor(ctx, si);
                double[] xs = new double[n];
                double[] ys = new double[n];
                for (int i = 0; i < n; i++) {
                    double val = (i < s.values().size() && s.values().get(i) != null) ? s.values().get(i) : 0.0;
                    double frac = Math.max(0.0, Math.min(1.0, val / maxVal));
                    double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                    xs[i] = cx + Math.cos(angle) * (radius * frac);
                    ys[i] = cy + Math.sin(angle) * (radius * frac);
                }
                gc.setFill(color.deriveColor(0, 1, 1, 0.22));
                gc.fillPolygon(xs, ys, n);
                gc.setStroke(color);
                gc.setLineWidth(2.2);
                gc.strokePolygon(xs, ys, n);

                gc.setFill(color);
                for (int i = 0; i < n; i++) {
                    gc.fillOval(xs[i] - 3.5, ys[i] - 3.5, 7, 7);
                }
            }
        }
    }

    // ── 39. PieChart (FX PieChart + Canvas for donut/semiCircular) ───────────

    public static final class PieChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            String variant = ComponentSupport.str(node.props(), "variant", "pie").toLowerCase();
            String appearance = ComponentSupport.str(node.props(), "appearance", "circular").toLowerCase();
            boolean useNativePie = "pie".equals(variant) && "circular".equals(appearance);

            box.getProperties().put("openui.pie.native", useNativePie);
            if (useNativePie) {
                PieChart chart = new PieChart();
                chart.setAnimated(false);
                chart.setLabelsVisible(true);
                chart.setPrefHeight(260);
                chart.getStyleClass().add("openui-chart");
                box.getChildren().add(chart);
                box.getProperties().put("openui.pie.fxchart", chart);
            } else {
                Canvas canvas = new Canvas(300, "semicircular".equals(appearance) ? 180 : 230);
                FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
                box.getChildren().addAll(canvas, legend);
                box.getProperties().put("openui.pie.canvas", canvas);
                box.getProperties().put("openui.pie.legend", legend);
            }
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "pie").toLowerCase();
            String appearance = ComponentSupport.str(node.props(), "appearance", "circular").toLowerCase();
            boolean wantNative = "pie".equals(variant) && "circular".equals(appearance);
            if (!Objects.equals(box.getProperties().get("openui.pie.native"), wantNative)) {
                return false;
            }

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            if (wantNative) {
                PieChart chart = (PieChart) box.getProperties().get("openui.pie.fxchart");
                ObservableList<PieChart.Data> fxData = FXCollections.observableArrayList();
                for (ChartDataSupport.SliceData s : slices) {
                    fxData.add(new PieChart.Data(s.category(), s.value()));
                }
                chart.setData(fxData);
                ChartDataSupport.applySeriesColorsToChart(chart, ctx);
                return true;
            }

            Canvas canvas = (Canvas) box.getProperties().get("openui.pie.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.pie.legend");
            boolean isDonut = "donut".equals(variant);
            boolean isSemi = "semicircular".equals(appearance);
            drawPieCanvas(canvas, slices, isDonut, isSemi, ctx);

            List<String> legendNames = new ArrayList<>(slices.size());
            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            for (ChartDataSupport.SliceData s : slices) {
                String pct = total > 0 ? String.format(" (%.0f%%)", (s.value() / total) * 100.0) : "";
                legendNames.add(s.category() + pct);
            }
            ChartDataSupport.updateLegend(legend, legendNames, ctx);
            return true;
        }

        private void drawPieCanvas(Canvas canvas, List<ChartDataSupport.SliceData> slices,
                                   boolean donut, boolean semi, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);

            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            if (slices.isEmpty() || total <= 0) return;

            double diameter = semi ? Math.min(w - 24, (h - 20) * 2) : Math.min(w, h) - 24;
            double x = (w - diameter) / 2.0;
            double y = semi ? (h - diameter / 2.0 - 10) : (h - diameter) / 2.0;
            double totalSweep = semi ? 180.0 : 360.0;
            double startAngle = semi ? 180.0 : 90.0;

            for (int i = 0; i < slices.size(); i++) {
                double sweep = (slices.get(i).value() / total) * totalSweep;
                gc.setFill(ComponentSupport.paletteColor(ctx, i));
                gc.fillArc(x, y, diameter, diameter, startAngle, -sweep, ArcType.ROUND);
                startAngle -= sweep;
            }

            if (donut) {
                double hole = diameter * 0.56;
                double hx = (w - hole) / 2.0;
                double hy = y + (diameter - hole) / 2.0;
                gc.setFill(ComponentSupport.themeSurface(ctx));
                gc.fillOval(hx, hy, hole, hole);

                gc.setFill(ComponentSupport.themeForeground(ctx));
                gc.setFont(Font.font("System", FontWeight.BOLD, 18));
                gc.setTextAlign(TextAlignment.CENTER);
                double textY = semi ? (h - 24) : (h / 2.0 + 4);
                gc.fillText(ComponentSupport.formatNumber(total), w / 2.0, textY);

                gc.setFill(ComponentSupport.themeMuted(ctx));
                gc.setFont(Font.font("System", FontWeight.NORMAL, 11));
                gc.fillText("Total", w / 2.0, textY + 15);
            }
        }
    }

    // ── 40. RadialChart (Canvas) ─────────────────────────────────────────────

    public static final class RadialChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            Canvas canvas = new Canvas(280, 230);
            FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
            box.getChildren().addAll(canvas, legend);
            box.getProperties().put("openui.radial.canvas", canvas);
            box.getProperties().put("openui.radial.legend", legend);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.radial.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.radial.legend");
            if (canvas == null || legend == null) return false;

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            drawRadial(canvas, slices, ctx);
            List<String> names = slices.stream()
                    .map(s -> s.category() + ": " + ComponentSupport.formatNumber(s.value()))
                    .toList();
            ChartDataSupport.updateLegend(legend, names, ctx);
            return true;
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
            double bandWidth = Math.max(8, (maxRadius * 0.72) / Math.max(1, count));
            double strokeW = Math.max(6, bandWidth * 0.65);

            gc.setLineCap(StrokeLineCap.ROUND);
            gc.setLineWidth(strokeW);

            Color trackColor = ComponentSupport.themeBorder(ctx);
            for (int i = 0; i < count; i++) {
                double r = maxRadius - i * bandWidth;
                if (r < 12) break;
                // Background ring track
                gc.setStroke(trackColor.deriveColor(0, 1, 1, 0.55));
                gc.strokeArc(cx - r, cy - r, r * 2, r * 2, 90, -270, ArcType.OPEN);

                // Value arc
                double sweep = (slices.get(i).value() / maxVal) * 270.0;
                gc.setStroke(ComponentSupport.paletteColor(ctx, i));
                gc.strokeArc(cx - r, cy - r, r * 2, r * 2, 90, -sweep, ArcType.OPEN);
            }
        }
    }

    // ── 41. SingleStackedBarChart (Canvas) ───────────────────────────────────

    public static final class SingleStackedBarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");

            Pane barHost = new Pane();
            barHost.setPrefHeight(36);
            barHost.setMinHeight(36);
            Canvas canvas = new Canvas(420, 36);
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
            box.getChildren().addAll(barHost, legend);
            box.getProperties().put("openui.ssb.canvas", canvas);
            box.getProperties().put("openui.ssb.legend", legend);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.ssb.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.ssb.legend");
            if (canvas == null || legend == null) return false;

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            box.getProperties().put("openui.ssb.last", slices);
            box.getProperties().put("openui.ssb.ctx", ctx);
            drawStackedBar(canvas, slices, ctx);

            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            List<String> names = slices.stream()
                    .map(s -> s.category() + (total > 0
                            ? String.format(" %.0f%%", (s.value() / total) * 100.0)
                            : ""))
                    .toList();
            ChartDataSupport.updateLegend(legend, names, ctx);
            return true;
        }

        private void drawStackedBar(Canvas canvas, List<ChartDataSupport.SliceData> slices, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);

            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            if (slices.isEmpty() || total <= 0) return;

            double barH = 26;
            double y = (h - barH) / 2.0;
            double x = 0;

            for (int i = 0; i < slices.size(); i++) {
                double segW = (slices.get(i).value() / total) * w;
                if (segW < 1) continue;
                gc.setFill(ComponentSupport.paletteColor(ctx, i));
                double radius = (i == 0 || i == slices.size() - 1) ? 8 : 0;
                gc.fillRoundRect(x, y, Math.max(1, segW - 1.5), barH, radius, radius);
                if (segW > 38) {
                    gc.setFill(Color.WHITE);
                    gc.setFont(Font.font("System", FontWeight.BOLD, 11));
                    gc.setTextAlign(TextAlignment.CENTER);
                    gc.fillText(String.format("%.0f%%", (slices.get(i).value() / total) * 100.0),
                            x + segW / 2.0, y + 17);
                }
                x += segW;
            }
        }
    }

    // ── 42. ScatterChart ─────────────────────────────────────────────────────

    public static final class ScatterChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-chart-container");
            ScatterChart<Number, Number> chart = new ScatterChart<>(new NumberAxis(), new NumberAxis());
            chart.setAnimated(false);
            chart.setPrefHeight(280);
            chart.getStyleClass().add("openui-chart");
            box.getChildren().add(chart);
            box.getProperties().put("openui.scatter.chart", chart);
            update(box, node, ctx);
            return box;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            ScatterChart<Number, Number> chart = (ScatterChart<Number, Number>) box.getProperties().get("openui.scatter.chart");
            if (chart == null) return false;

            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            chart.getXAxis().setLabel(xl != null && !xl.isBlank() ? xl : null);
            chart.getYAxis().setLabel(yl != null && !yl.isBlank() ? yl : null);

            List<ChartDataSupport.ScatterSeriesData> datasets = ChartDataSupport.extractScatter(node.props());
            ObservableList<XYChart.Series<Number, Number>> fxSeriesList = FXCollections.observableArrayList();
            for (ChartDataSupport.ScatterSeriesData ds : datasets) {
                XYChart.Series<Number, Number> s = new XYChart.Series<>();
                s.setName(ds.name());
                for (ChartDataSupport.ScatterPoint pt : ds.points()) {
                    s.getData().add(new XYChart.Data<>(pt.x(), pt.y()));
                }
                fxSeriesList.add(s);
            }
            chart.setData(fxSeriesList);
            ChartDataSupport.applySeriesColorsToChart(chart, ctx);
            return true;
        }
    }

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
            l.getStyleClass().add("openui-chart-data-" + kind.toLowerCase());
            return l;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            return existing instanceof Label;
        }
    }
}
