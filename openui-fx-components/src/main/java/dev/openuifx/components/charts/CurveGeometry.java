package dev.openuifx.components.charts;

import dev.openuifx.components.charts.CartesianCharts.CurveVariant;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.chart.Axis;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.PathElement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Curve geometry for LineChart and AreaChart: linear, natural and step paths, broken at missing values. */
final class CurveGeometry {

    private CurveGeometry() {}

    /**
     * The displayed points of a series, split into runs of adjacent categories. A category the
     * series has no value for ends a run, so the line breaks there instead of bridging the gap
     * or dropping to zero, as upstream does for a missing value.
     */
    static List<List<double[]>> displayedRuns(
            XYChart.Series<String, Number> series,
            Axis<String> xAxis,
            Axis<Number> yAxis
    ) {
        Map<String, Integer> order = new HashMap<>();
        if (xAxis instanceof CategoryAxis categories) {
            for (String c : categories.getCategories()) order.putIfAbsent(c, order.size());
        }
        List<List<double[]>> runs = new ArrayList<>();
        List<double[]> run = null;
        int previous = Integer.MIN_VALUE;
        for (XYChart.Data<String, Number> d : series.getData()) {
            if (d.getXValue() == null || d.getYValue() == null) continue;
            double x = xAxis.getDisplayPosition(d.getXValue());
            double y = yAxis.getDisplayPosition(d.getYValue());
            if (!Double.isFinite(x) || !Double.isFinite(y)) continue;
            int index = order.getOrDefault(d.getXValue(), previous + 1);
            if (run == null || index != previous + 1) {
                run = new ArrayList<>();
                runs.add(run);
            }
            run.add(new double[]{x, y});
            previous = index;
        }
        return runs;
    }

    /** Draws each run as its own piece of the path. */
    static void applyRuns(ObservableList<PathElement> elements, List<List<double[]>> runs,
                          CurveVariant variant, boolean fill, double baseY) {
        List<PathElement> out = new ArrayList<>();
        for (List<double[]> run : runs) {
            ObservableList<PathElement> piece = FXCollections.observableArrayList();
            applyCurveElements(piece, run, variant, fill, baseY);
            out.addAll(piece);
        }
        elements.setAll(out);
    }

    /**
     * Rewrites {@code elements} with {@link CurveVariant#LINEAR}, {@link CurveVariant#STEP}
     * (step-after), or {@link CurveVariant#NATURAL} (Fritsch-Carlson monotone cubic spline)
     * path elements. When {@code fill} is true, closes the path along {@code baseY}.
     */
    static void applyCurveElements(
            ObservableList<PathElement> elements,
            List<double[]> pts,
            CurveVariant variant,
            boolean fill,
            double baseY
    ) {
        elements.clear();
        int n = pts.size();
        if (n == 0) return;

        double x0 = pts.get(0)[0];
        double y0 = pts.get(0)[1];
        if (n == 1) {
            if (!fill) elements.add(new MoveTo(x0, y0));
            return;
        }

        if (fill) {
            elements.add(new MoveTo(x0, baseY));
            elements.add(new LineTo(x0, y0));
        } else {
            elements.add(new MoveTo(x0, y0));
        }

        switch (variant) {
            case STEP -> {
                for (int i = 1; i < n; i++) {
                    double prevY = pts.get(i - 1)[1];
                    double curX = pts.get(i)[0];
                    double curY = pts.get(i)[1];
                    elements.add(new LineTo(curX, prevY));
                    elements.add(new LineTo(curX, curY));
                }
            }
            case NATURAL -> {
                double[] xs = new double[n];
                double[] ys = new double[n];
                for (int i = 0; i < n; i++) {
                    xs[i] = pts.get(i)[0];
                    ys[i] = pts.get(i)[1];
                }
                double[] dx = new double[n - 1];
                double[] m = new double[n - 1];
                for (int i = 0; i < n - 1; i++) {
                    dx[i] = xs[i + 1] - xs[i];
                    m[i] = Math.abs(dx[i]) < 1e-9 ? 0.0 : (ys[i + 1] - ys[i]) / dx[i];
                }
                double[] t = new double[n];
                t[0] = m[0];
                t[n - 1] = m[n - 2];
                for (int i = 1; i < n - 1; i++) {
                    if (m[i - 1] * m[i] <= 0.0) {
                        t[i] = 0.0;
                    } else {
                        double w1 = 2.0 * dx[i] + dx[i - 1];
                        double w2 = dx[i] + 2.0 * dx[i - 1];
                        t[i] = (w1 + w2) / (w1 / m[i - 1] + w2 / m[i]);
                    }
                }
                for (int i = 0; i < n - 1; i++) {
                    if (Math.abs(m[i]) < 1e-9) {
                        t[i] = 0.0;
                        t[i + 1] = 0.0;
                    } else {
                        double alpha = t[i] / m[i];
                        double beta = t[i + 1] / m[i];
                        double magSq = alpha * alpha + beta * beta;
                        if (magSq > 9.0) {
                            double tau = 3.0 / Math.sqrt(magSq);
                            t[i] = tau * alpha * m[i];
                            t[i + 1] = tau * beta * m[i];
                        }
                    }
                }
                for (int i = 0; i < n - 1; i++) {
                    double thirdDx = dx[i] / 3.0;
                    double cp1x = xs[i] + thirdDx;
                    double cp1y = ys[i] + t[i] * thirdDx;
                    double cp2x = xs[i + 1] - thirdDx;
                    double cp2y = ys[i + 1] - t[i + 1] * thirdDx;
                    elements.add(new CubicCurveTo(cp1x, cp1y, cp2x, cp2y, xs[i + 1], ys[i + 1]));
                }
            }
            case LINEAR -> {
                for (int i = 1; i < n; i++) {
                    elements.add(new LineTo(pts.get(i)[0], pts.get(i)[1]));
                }
            }
        }

        if (fill) {
            elements.add(new LineTo(pts.get(n - 1)[0], baseY));
            elements.add(new ClosePath());
        }
    }
}
