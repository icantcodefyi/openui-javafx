package dev.openuifx.components.support;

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

    /**
     * Installs react-ui's axis label format on a number axis. The precision follows the axis's
     * current tick unit, so it is read each time a label is made.
     *
     * @param axis the axis
     */
    public static void installAxisFormat(NumberAxis axis) {
        if (axis.getTickLabelFormatter() instanceof AxisFormat) return;
        axis.setTickLabelFormatter(new AxisFormat(axis));
    }

    private static final class AxisFormat extends StringConverter<Number> {
        private final NumberAxis axis;

        AxisFormat(NumberAxis axis) { this.axis = axis; }

        @Override public String toString(Number value) {
            if (value == null) return "";
            double first = axis.getLowerBound();
            return axisLabel(value.doubleValue(), axisPrecision(first, first + axis.getTickUnit()));
        }

        @Override public Number fromString(String text) { throw new UnsupportedOperationException(); }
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
