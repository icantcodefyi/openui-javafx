package dev.openuifx.components.support;

import javafx.beans.InvalidationListener;
import javafx.scene.chart.NumberAxis;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Chart number formats ported from react-ui 0.20.6: {@code numberTickFormatter} and
 * {@code createAxisTickFormatter} in {@code utils/styleUtils.ts}, and {@code tooltipNumberFormatter}
 * in {@code PortalTooltip/utils}. JavaScript's {@code toFixed} rounds the exact binary value half
 * away from zero, which {@link BigDecimal} reproduces.
 */
public final class ChartFormat {
    private ChartFormat() {}

    /**
     * Abbreviates a value as react-ui's chart labels do: {@code 12K}, {@code 1.2M}, {@code 3B},
     * {@code 4T}. Below 1000, a whole number stays whole and a fraction keeps two decimals.
     *
     * @param value the value
     * @return the label
     */
    public static String abbreviate(double value) {
        double abs = Math.abs(value);
        if (abs >= 1e12) return fixed(value / 1e12, abs >= 10e12 ? 0 : 1) + "T";
        if (abs >= 1e9) return fixed(value / 1e9, abs >= 10e9 ? 0 : 1) + "B";
        if (abs >= 1e6) return fixed(value / 1e6, abs >= 10e6 ? 0 : 1) + "M";
        if (abs >= 1e3) return fixed(value / 1e3, abs >= 10e3 ? 0 : 1) + "K";
        if (value % 1 != 0) return fixed(value, 2);
        return plain(value);
    }

    /**
     * The decimals react-ui gives every label of an axis, from its first two ticks.
     *
     * @param first  the first tick
     * @param second the second tick
     * @return the number of decimals, or -1 to fall back to {@link #abbreviate}
     */
    public static int axisPrecision(double first, double second) {
        double gap = Math.abs(second - first);
        if (!Double.isFinite(gap) || gap == 0) return -1;
        // Account for rounding in the subtraction, e.g. 0.3 - 0.2 is just below 0.1.
        double roundingError = Math.max(Math.abs(first), Math.abs(second)) * Math.ulp(1.0);
        return (int) Math.max(0, -Math.floor(Math.log10(gap + roundingError)));
    }

    /**
     * The precision for ticks JavaFX chose. d3 spaces ticks by 1, 2 or 5 times a power of ten,
     * where {@link #axisPrecision} already shows every tick exactly. JavaFX also spaces them by
     * 2.5 or 0.25, which that rule would round ({@code 7.5} to {@code 8}), so this keeps the
     * decimals the spacing needs.
     *
     * @param first  the first tick
     * @param second the second tick
     * @return the number of decimals, or -1 to fall back to {@link #abbreviate}
     */
    public static int fxAxisPrecision(double first, double second) {
        int precision = axisPrecision(first, second);
        if (precision < 0) return precision;
        double gap = Math.abs(second - first);
        int needed = Math.max(0, BigDecimal.valueOf(gap).round(new java.math.MathContext(12)).stripTrailingZeros().scale());
        return Math.max(precision, Math.min(needed, 12));
    }

    /**
     * Formats one axis label: zero and values of 1000 or more are abbreviated, and the rest take
     * the precision of the tick spacing.
     *
     * @param value     the tick value
     * @param precision from {@link #axisPrecision}
     * @return the label
     */
    public static String axisLabel(double value, int precision) {
        if (precision < 0 || value == 0 || Math.abs(value) >= 1000) return abbreviate(value);
        return precision <= 100 ? fixed(value, precision) : plain(value);
    }

    /** About how many intervals an axis is split into, as react-ui's charts ask d3 for 5 ticks. */
    static final int TICK_COUNT = 5;

    /**
     * The tick spacing d3's {@code tickIncrement} picks for about {@code count} intervals over
     * {@code [start, stop]}: 1, 2 or 5 times a power of ten.
     *
     * @param start the low end
     * @param stop  the high end
     * @param count the number of intervals wanted
     * @return the spacing, or NaN for an empty or non-finite span
     */
    public static double niceStep(double start, double stop, int count) {
        double span = Math.abs(stop - start);
        if (!Double.isFinite(span) || span == 0 || count <= 0) return Double.NaN;
        double rough = span / count;
        double power = Math.pow(10, Math.floor(Math.log10(rough)));
        double error = rough / power;
        double factor = error >= Math.sqrt(50) ? 10 : error >= Math.sqrt(10) ? 5 : error >= Math.sqrt(2) ? 2 : 1;
        return factor * power;
    }

    /**
     * Widens {@code [min, max]} to whole multiples of a {@link #niceStep}, as d3's {@code nice} does.
     *
     * @param min   the lowest value
     * @param max   the highest value
     * @param count the number of intervals wanted
     * @return the low end, the high end and the spacing
     */
    public static double[] niceRange(double min, double max, int count) {
        if (max < min) {
            double t = min;
            min = max;
            max = t;
        }
        if (min == max) {
            double pad = min == 0 ? 1 : Math.abs(min) / 2;
            if (min >= 0 && min - pad < 0) min = 0;
            else min -= pad;
            max += pad;
        }
        double step = niceStep(min, max, count);
        // As d3: the wider range can call for a coarser step, so settle it again.
        for (int i = 0; i < 10; i++) {
            double lower = Math.floor(min / step) * step;
            double upper = Math.ceil(max / step) * step;
            double next = niceStep(lower, upper, count);
            if (next == step) return new double[]{clean(lower, step), clean(upper, step), step};
            step = next;
        }
        return new double[]{clean(Math.floor(min / step) * step, step), clean(Math.ceil(max / step) * step, step), step};
    }

    /** Rounds away the binary error in a multiple of {@code step}, so 3 * 0.1 is 0.3. */
    private static double clean(double value, double step) {
        int decimals = Math.max(0, -(int) Math.floor(Math.log10(step)));
        return BigDecimal.valueOf(value).setScale(decimals + 1, RoundingMode.HALF_EVEN).doubleValue() + 0.0;
    }

    /**
     * A number axis that spaces and labels its ticks as react-ui does: ticks at 1, 2 or 5 times a
     * power of ten over a range widened to whole ticks, and labels abbreviated from 1000 up, and
     * below that with the decimals of the tick spacing.
     *
     * <p>Call {@link #fitAxis} with the data's extent whenever the data changes. Until then the
     * axis ranges itself as JavaFX does. A fitted range depends only on the data, not on the axis
     * length, so the labels JavaFX measures to size the axis are the labels it then shows, and an
     * axis title never runs into them.
     *
     * @return the axis
     */
    public static NumberAxis numberAxis() {
        NumberAxis axis = new NumberAxis();
        axis.setAnimated(false);
        axis.setTickLabelFormatter(new AxisLabels(axis));
        int[] measured = {precision(axis)};
        InvalidationListener relayout = o -> {
            int now = precision(axis);
            if (now == measured[0]) return;
            measured[0] = now;
            if (axis.getParent() != null) axis.getParent().requestLayout();
        };
        axis.lowerBoundProperty().addListener(relayout);
        axis.tickUnitProperty().addListener(relayout);
        // An axis places its labels again only when its length or range changes, so a left axis
        // that only grows wider would keep labels placed for the old width. A new formatter
        // invalidates the range.
        axis.widthProperty().addListener(o -> {
            if (axis.getSide() != null && axis.getSide().isVertical()) axis.setTickLabelFormatter(new AxisLabels(axis));
        });
        axis.heightProperty().addListener(o -> {
            if (axis.getSide() != null && axis.getSide().isHorizontal()) axis.setTickLabelFormatter(new AxisLabels(axis));
        });
        return axis;
    }

    /**
     * Ranges {@code axis} over d3's nice range for values from {@code min} to {@code max}, with
     * zero in it when the axis forces zero. Without finite values the axis ranges itself again.
     *
     * @param axis an axis from {@link #numberAxis}
     * @param min  the lowest value shown
     * @param max  the highest value shown
     */
    public static void fitAxis(NumberAxis axis, double min, double max) {
        if (!Double.isFinite(min) || !Double.isFinite(max)) {
            axis.setAutoRanging(true);
            return;
        }
        if (axis.isForceZeroInRange()) {
            min = Math.min(min, 0);
            max = Math.max(max, 0);
        }
        double[] range = niceRange(min, max, TICK_COUNT);
        axis.setAutoRanging(false);
        // The bounds first: the tick spacing listener reads them to work out label decimals.
        if (axis.getLowerBound() != range[0]) axis.setLowerBound(range[0]);
        if (axis.getUpperBound() != range[1]) axis.setUpperBound(range[1]);
        if (axis.getTickUnit() != range[2]) axis.setTickUnit(range[2]);
    }

    private static final class AxisLabels extends StringConverter<Number> {
        private final NumberAxis axis;

        AxisLabels(NumberAxis axis) { this.axis = axis; }

        @Override public String toString(Number value) {
            return value == null ? "" : axisLabel(value.doubleValue(), precision(axis));
        }

        @Override public Number fromString(String text) { throw new UnsupportedOperationException(); }
    }

    private static int precision(NumberAxis axis) {
        double first = axis.getLowerBound();
        return fxAxisPrecision(first, first + axis.getTickUnit());
    }

    /**
     * Formats a tooltip value as react-ui does: below 100,000 with US grouping and up to three
     * decimals; above, scaled to K, M, B or T and cut, not rounded, to one decimal.
     *
     * @param value the value
     * @return the text
     */
    public static String tooltip(double value) {
        if (!Double.isFinite(value)) return String.valueOf(value);
        String sign = value < 0 ? "-" : "";
        double abs = Math.abs(value);
        if (abs < 100000) {
            var format = new DecimalFormat("#,##0.###", DecimalFormatSymbols.getInstance(Locale.US));
            format.setRoundingMode(RoundingMode.HALF_EVEN);
            BigDecimal rounded = BigDecimal.valueOf(abs).setScale(3, RoundingMode.HALF_UP);
            return sign + format.format(rounded);
        }
        String[] units = {"", "K", "M", "B", "T"};
        int unit = 0;
        double scaled = abs;
        while (scaled >= 1000 && unit < units.length - 1) {
            scaled /= 1000;
            unit++;
        }
        return sign + plain(Math.floor(scaled * 10) / 10) + units[unit];
    }

    /**
     * A share as react-ui's {@code formatPercentage} writes it, with one decimal.
     *
     * @param value the part
     * @param total the whole
     * @return the text, such as {@code 42.5%}
     */
    public static String percent(double value, double total) {
        if (total == 0) return "0%";
        return fixed(value / total * 100, 1) + "%";
    }

    /** JavaScript's {@code value.toFixed(digits)}. */
    static String fixed(double value, int digits) {
        String text = new BigDecimal(value).setScale(digits, RoundingMode.HALF_UP).toPlainString();
        return value < 0 && !text.startsWith("-") ? "-" + text : text;
    }

    /** JavaScript's {@code String(value)} for values in the plain-notation range. */
    static String plain(double value) {
        if (value == 0) return "0";
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
