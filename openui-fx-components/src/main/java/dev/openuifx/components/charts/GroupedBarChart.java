package dev.openuifx.components.charts;

import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A grouped bar chart whose series can share a bar, as upstream's {@code stackGroups} does.
 * Series with the same stack ID stack in one slot, in series order, positive values upward
 * and negative values downward from zero. A series without an ID keeps a slot of its own.
 * Without shared IDs the chart lays out exactly as {@link BarChart}.
 */
public final class GroupedBarChart extends BarChart<String, Number> {
    private Map<String, Object> stackGroups = Map.of();

    public GroupedBarChart(CategoryAxis xAxis, NumberAxis yAxis) {
        super(xAxis, yAxis);
    }

    public Map<String, Object> getStackGroups() { return stackGroups; }

    /** Series name to stack ID. A null map clears the groups. */
    public void setStackGroups(Map<String, Object> groups) {
        Map<String, Object> next = groups == null || groups.isEmpty() ? Map.of() : new LinkedHashMap<>(groups);
        if (next.equals(stackGroups)) return;
        stackGroups = next;
        updateAxisRange();
        requestChartLayout();
    }

    /** Series indices per bar slot. Slots keep the order of their first series. */
    public List<List<Integer>> slots() {
        List<List<Integer>> slots = new ArrayList<>();
        Map<Object, List<Integer>> byId = new HashMap<>();
        for (int i = 0; i < getData().size(); i++) {
            String name = getData().get(i).getName();
            List<Integer> slot = null;
            boolean grouped = name != null && stackGroups.containsKey(name);
            if (grouped) slot = byId.get(stackGroups.get(name));
            if (slot == null) {
                slot = new ArrayList<>();
                slots.add(slot);
                if (grouped) byId.put(stackGroups.get(name), slot);
            }
            slot.add(i);
        }
        return slots;
    }

    private List<Map<String, Data<String, Number>>> pointsByCategory() {
        List<Map<String, Data<String, Number>>> out = new ArrayList<>(getData().size());
        for (Series<String, Number> series : getData()) {
            Map<String, Data<String, Number>> points = new HashMap<>();
            for (Data<String, Number> d : series.getData()) points.putIfAbsent(d.getXValue(), d);
            out.add(points);
        }
        return out;
    }

    private static double value(Data<String, Number> point) {
        Number v = point == null ? null : point.getYValue();
        return v == null || !Double.isFinite(v.doubleValue()) ? 0 : v.doubleValue();
    }

    @Override
    protected void updateAxisRange() {
        super.updateAxisRange();
        var slots = slots();
        if (slots.size() == getData().size() || !getYAxis().isAutoRanging()) return;
        var points = pointsByCategory();
        List<Number> extents = new ArrayList<>();
        for (String category : ((CategoryAxis) getXAxis()).getCategories()) {
            for (List<Integer> slot : slots) {
                double positive = 0, negative = 0;
                for (int series : slot) {
                    double v = value(points.get(series).get(category));
                    if (v >= 0) positive += v;
                    else negative += v;
                }
                extents.add(positive);
                extents.add(negative);
            }
        }
        getYAxis().invalidateRange(extents);
    }

    @Override
    protected void layoutPlotChildren() {
        var slots = slots();
        if (slots.size() == getData().size()) {
            super.layoutPlotChildren();
            return;
        }
        CategoryAxis xAxis = (CategoryAxis) getXAxis();
        NumberAxis yAxis = (NumberAxis) getYAxis();
        // The same band arithmetic as BarChart, with one band per slot instead of per series.
        double space = xAxis.getCategorySpacing();
        double barWidth = (space - (getCategoryGap() + getBarGap())) / slots.size() - getBarGap();
        if (barWidth <= 0) barWidth = 1;
        double offset = -((space - getCategoryGap()) / 2);
        var points = pointsByCategory();
        for (String category : xAxis.getCategories()) {
            double center = xAxis.getDisplayPosition(category);
            if (Double.isNaN(center)) continue;
            for (int s = 0; s < slots.size(); s++) {
                double left = center + offset + (barWidth + getBarGap()) * s;
                double positive = 0, negative = 0;
                for (int series : slots.get(s)) {
                    Data<String, Number> point = points.get(series).get(category);
                    if (point == null || point.getNode() == null) continue;
                    double v = value(point);
                    double from = v >= 0 ? positive : negative;
                    double to = from + v;
                    if (v >= 0) positive = to;
                    else negative = to;
                    double a = yAxis.getDisplayPosition(from);
                    double b = yAxis.getDisplayPosition(to);
                    point.getNode().resizeRelocate(left, Math.min(a, b), barWidth, Math.abs(a - b));
                }
            }
        }
    }
}
