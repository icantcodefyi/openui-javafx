package dev.openuifx.components.golden;

import dev.openuifx.components.forms.SliderComponents;
import dev.openuifx.components.support.PlotterMotion;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.Axis;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Labeled;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Slider;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, cross-OS scene-graph serializer and tolerance-aware comparator for golden layout
 * snapshots.
 *
 * <p>Serialization captures every semantic node's type, style classes, key properties (text,
 * prompt, selected, disabled, value, orientation, chart axes/series/slices, image/canvas sizes),
 * visibility/managed flags, and rounded layout bounds ({@code bounds=[x, y, w, h]}). Private
 * JavaFX control skins (such as {@code LabeledText}, scrollbars, carets, and auto-ranged axis
 * tick-mark nodes) are intentionally omitted so snapshots stay stable across macOS, Linux and
 * Windows font rasterizers.
 */
final class SceneSnapshot {

    /** Absolute and relative tolerances for bounds comparison across OS font engines. */
    static final long POSITION_ABS_TOLERANCE = 16L;
    static final long SIZE_ABS_TOLERANCE = 12L;
    static final double RELATIVE_TOLERANCE = 0.15;

    private static final String BOUNDS_MARKER = " bounds=[";
    private static final Pattern BOUNDS_PATTERN = Pattern.compile(
            "^\\[(-?\\d+), (-?\\d+), (-?\\d+), (-?\\d+)]$");

    private SceneSnapshot() {}

    /** Serializes {@code root} into a deterministic multi-line text representation. */
    static String serialize(Node root) {
        StringBuilder sb = new StringBuilder();
        writeNode(root, 0, sb);
        return sb.toString();
    }

    private static void writeNode(Node node, int depth, StringBuilder sb) {
        if (node == null) return;
        indent(sb, depth);
        sb.append(typeName(node));

        List<String> classes = uniqueClasses(node);
        if (!classes.isEmpty()) {
            sb.append(" [");
            for (int i = 0; i < classes.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append('.').append(classes.get(i));
            }
            sb.append(']');
        }

        appendProperties(node, sb);

        sb.append(" visible=").append(node.isVisible());
        if (!node.isManaged()) {
            sb.append(" managed=false");
        }

        // Hidden nodes are often unlaid-out; omit bounds for them so unpositioned coordinates
        // cannot vary across platforms, while still recording their visibility and managed flags.
        if (node.isVisible()) {
            Bounds b = node.getBoundsInParent();
            sb.append(BOUNDS_MARKER)
                    .append(round(b.getMinX())).append(", ")
                    .append(round(b.getMinY())).append(", ")
                    .append(round(b.getWidth())).append(", ")
                    .append(round(b.getHeight())).append("]");
        }
        sb.append('\n');

        // Do not descend into hidden subtrees or private JavaFX control skins.
        if (!node.isVisible()) return;
        if (node instanceof PlotterMotion.DraftingOverlay) return;

        if (node instanceof Labeled labeled) {
            if (labeled.getGraphic() != null) {
                writeNode(labeled.getGraphic(), depth + 1, sb);
            }
            return;
        }
        if (node instanceof TextInputControl
                || node instanceof ComboBoxBase<?>
                || node instanceof Slider
                || node instanceof Separator
                || node instanceof ScrollBar
                || node instanceof ProgressIndicator
                || node instanceof XYChart<?, ?>
                || node instanceof PieChart) {
            return;
        }
        if (node instanceof ScrollPane scrollPane) {
            if (scrollPane.getContent() != null) {
                writeNode(scrollPane.getContent(), depth + 1, sb);
            }
            return;
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                writeNode(child, depth + 1, sb);
            }
        }
    }

    private static void appendProperties(Node node, StringBuilder sb) {
        if (node instanceof Labeled l) {
            String text = l.getText();
            if (text != null && !text.isEmpty()) {
                sb.append(" text=\"").append(escape(text)).append('"');
            }
            if (l instanceof CheckBox cb) {
                sb.append(" selected=").append(cb.isSelected());
                if (cb.isIndeterminate()) sb.append(" indeterminate=true");
            } else if (l instanceof ToggleButton tb) {
                sb.append(" selected=").append(tb.isSelected());
            }
            if (l instanceof ButtonBase) {
                sb.append(" disabled=").append(l.isDisabled());
            } else if (l.isDisabled()) {
                sb.append(" disabled=true");
            }
        } else if (node instanceof Text t) {
            String text = t.getText();
            if (text != null && !text.isEmpty()) {
                sb.append(" text=\"").append(escape(text)).append('"');
            }
            if (t.isDisabled()) sb.append(" disabled=true");
        } else if (node instanceof TextInputControl input) {
            String text = input.getText();
            sb.append(" text=\"").append(escape(text == null ? "" : text)).append('"');
            String prompt = input.getPromptText();
            if (prompt != null && !prompt.isEmpty()) {
                sb.append(" prompt=\"").append(escape(prompt)).append('"');
            }
            sb.append(" disabled=").append(input.isDisabled());
            if (!input.isEditable()) sb.append(" editable=false");
        } else if (node instanceof DatePicker dp) {
            sb.append(" value=\"").append(dp.getValue() == null ? "" : dp.getValue().toString()).append('"');
            String prompt = dp.getPromptText();
            if (prompt != null && !prompt.isEmpty()) {
                sb.append(" prompt=\"").append(escape(prompt)).append('"');
            }
            sb.append(" disabled=").append(dp.isDisabled());
        } else if (node instanceof ComboBox<?> cb) {
            Object val = cb.getValue();
            sb.append(" value=\"").append(val == null ? "" : escape(String.valueOf(val))).append('"');
            String prompt = cb.getPromptText();
            if (prompt != null && !prompt.isEmpty()) {
                sb.append(" prompt=\"").append(escape(prompt)).append('"');
            }
            if (cb.getItems() != null && !cb.getItems().isEmpty()) {
                sb.append(" items=[");
                for (int i = 0; i < cb.getItems().size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append('"').append(escape(String.valueOf(cb.getItems().get(i)))).append('"');
                }
                sb.append(']');
            }
            sb.append(" disabled=").append(cb.isDisabled());
        } else if (node instanceof Slider s) {
            sb.append(" value=").append(formatNum(s.getValue()))
                    .append(" range=[").append(formatNum(s.getMin())).append("..")
                    .append(formatNum(s.getMax())).append(']')
                    .append(" disabled=").append(s.isDisabled());
        } else if (node instanceof SliderComponents.RangeSliderControl rs) {
            sb.append(" value=[").append(formatNum(rs.getLowValue())).append(", ")
                    .append(formatNum(rs.getHighValue())).append(']')
                    .append(" disabled=").append(rs.isDisabled());
        } else if (node instanceof Separator sep) {
            sb.append(" orientation=").append(sep.getOrientation());
        } else if (node instanceof ProgressIndicator pi) {
            sb.append(" value=").append(formatNum(pi.getProgress()));
            if (pi.isDisabled()) sb.append(" disabled=true");
        } else if (node instanceof ImageView iv) {
            Image img = iv.getImage();
            if (img != null && !img.isError()) {
                sb.append(" image=").append(round(img.getWidth())).append('x').append(round(img.getHeight()));
            }
            if (iv.isDisabled()) sb.append(" disabled=true");
        } else if (node instanceof Canvas canvas) {
            sb.append(" canvas=").append(round(canvas.getWidth())).append('x').append(round(canvas.getHeight()));
            if (canvas.getAccessibleText() != null && !canvas.getAccessibleText().isBlank()) {
                sb.append(" accessible=\"").append(escape(canvas.getAccessibleText())).append('"');
            }
        } else if (node instanceof XYChart<?, ?> chart) {
            appendXYChartProperties(chart, sb);
        } else if (node instanceof PieChart pie) {
            sb.append(" slices=[");
            for (int i = 0; i < pie.getData().size(); i++) {
                if (i > 0) sb.append(", ");
                PieChart.Data d = pie.getData().get(i);
                sb.append('"').append(escape(d.getName())).append("\":").append(formatNum(d.getPieValue()));
            }
            sb.append(']');
        } else if (node.isDisabled()) {
            sb.append(" disabled=true");
        }
    }

    private static void appendXYChartProperties(XYChart<?, ?> chart, StringBuilder sb) {
        Axis<?> xAxis = chart.getXAxis();
        Axis<?> yAxis = chart.getYAxis();
        if (xAxis != null && xAxis.getLabel() != null && !xAxis.getLabel().isEmpty()) {
            sb.append(" xLabel=\"").append(escape(xAxis.getLabel())).append('"');
        }
        if (yAxis != null && yAxis.getLabel() != null && !yAxis.getLabel().isEmpty()) {
            sb.append(" yLabel=\"").append(escape(yAxis.getLabel())).append('"');
        }
        if (xAxis instanceof CategoryAxis ca && !ca.getCategories().isEmpty()) {
            appendCategories("categories", ca.getCategories(), sb);
        } else if (yAxis instanceof CategoryAxis ca && !ca.getCategories().isEmpty()) {
            appendCategories("categories", ca.getCategories(), sb);
        }
        sb.append(" series=[");
        for (int i = 0; i < chart.getData().size(); i++) {
            if (i > 0) sb.append("; ");
            XYChart.Series<?, ?> s = chart.getData().get(i);
            sb.append('"').append(escape(s.getName() == null ? "" : s.getName())).append("\":(");
            for (int j = 0; j < s.getData().size(); j++) {
                if (j > 0) sb.append(", ");
                XYChart.Data<?, ?> d = s.getData().get(j);
                sb.append(formatChartVal(d.getXValue())).append('=').append(formatChartVal(d.getYValue()));
            }
            sb.append(')');
        }
        sb.append(']');
    }

    private static void appendCategories(String key, List<String> categories, StringBuilder sb) {
        sb.append(' ').append(key).append("=[");
        for (int i = 0; i < categories.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append('"').append(escape(categories.get(i))).append('"');
        }
        sb.append(']');
    }

    private static String formatChartVal(Object v) {
        if (v instanceof Number n) return formatNum(n.doubleValue());
        return v == null ? "null" : escape(String.valueOf(v));
    }

    private static String typeName(Node node) {
        Class<?> cls = node.getClass();
        while (cls.isAnonymousClass() || cls.isLocalClass() || cls.isSynthetic()) {
            cls = cls.getSuperclass();
        }
        return cls.getSimpleName();
    }

    private static List<String> uniqueClasses(Node node) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String c : node.getStyleClass()) {
            if (c != null && !c.isBlank()) set.add(c);
        }
        return new ArrayList<>(set);
    }

    private static String formatNum(double value) {
        if (!Double.isFinite(value)) return "0";
        if (Math.abs(value - Math.rint(value)) < 1e-6) {
            return Long.toString(Math.round(value));
        }
        return String.format(Locale.US, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static long round(double value) {
        return Double.isFinite(value) ? Math.round(value) : 0L;
    }

    private static String escape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static void indent(StringBuilder sb, int depth) {
        for (int i = 0; i < depth; i++) sb.append("  ");
    }

    // ── Section-aware, tolerance-aware comparison ────────────────────────────

    /**
     * Compares an expected golden document against an actual rendered document.
     *
     * <p>Section names, tree structure, node types, style classes, properties and visibility must
     * match exactly. Layout bounds ({@code bounds=[x, y, w, h]}) are checked with cross-OS
     * font-metric tolerance while still forbidding zero/non-zero collapses.
     *
     * @return an empty Optional if the snapshots match, otherwise a detailed diff report
     */
    static Optional<String> diff(String goldenName, String expectedText, String actualText) {
        Map<String, List<String>> expectedSections = parseSections(expectedText);
        Map<String, List<String>> actualSections = parseSections(actualText);

        List<String> problems = new ArrayList<>();
        for (String sec : expectedSections.keySet()) {
            if (!actualSections.containsKey(sec)) {
                problems.add("Missing section in actual output: " + sec);
            }
        }
        for (String sec : actualSections.keySet()) {
            if (!expectedSections.containsKey(sec)) {
                problems.add("Unexpected section in actual output: " + sec);
            }
        }

        for (Map.Entry<String, List<String>> entry : expectedSections.entrySet()) {
            String sec = entry.getKey();
            List<String> exp = entry.getValue();
            List<String> act = actualSections.get(sec);
            if (act == null) continue;
            diffSection(sec, exp, act, problems);
        }

        if (problems.isEmpty()) return Optional.empty();

        StringBuilder report = new StringBuilder();
        report.append("Golden snapshot mismatch for ").append(goldenName)
                .append(" (").append(problems.size())
                .append(problems.size() == 1 ? " difference" : " differences").append("):\n");
        int limit = Math.min(problems.size(), 15);
        for (int i = 0; i < limit; i++) {
            report.append("  ").append(i + 1).append(". ").append(problems.get(i)).append('\n');
        }
        if (problems.size() > limit) {
            report.append("  ... and ").append(problems.size() - limit).append(" more differences.\n");
        }
        report.append("To regenerate golden snapshots if this change is intentional, run:\n")
                .append("  ./gradlew :openui-fx-components:test -Pmonocle --tests '*ComponentGoldenSnapshotTest' -PupdateGoldens\n");
        return Optional.of(report.toString());
    }

    private static void diffSection(String section, List<String> exp, List<String> act, List<String> problems) {
        int common = Math.min(exp.size(), act.size());
        for (int i = 0; i < common; i++) {
            String expLine = exp.get(i);
            String actLine = act.get(i);
            if (expLine.equals(actLine)) continue;

            int expIdx = expLine.lastIndexOf(BOUNDS_MARKER);
            int actIdx = actLine.lastIndexOf(BOUNDS_MARKER);
            if (expIdx < 0 || actIdx < 0) {
                problems.add("[" + section + "] line " + (i + 1) + " differs:\n"
                        + "      expected: " + expLine + "\n"
                        + "      actual:   " + actLine);
                continue;
            }

            String expPrefix = expLine.substring(0, expIdx);
            String actPrefix = actLine.substring(0, actIdx);
            if (!expPrefix.equals(actPrefix)) {
                problems.add("[" + section + "] line " + (i + 1) + " structure/properties differ:\n"
                        + "      expected: " + expPrefix + "\n"
                        + "      actual:   " + actPrefix);
                continue;
            }

            long[] expBounds = parseBounds(expLine.substring(expIdx + BOUNDS_MARKER.length() - 1));
            long[] actBounds = parseBounds(actLine.substring(actIdx + BOUNDS_MARKER.length() - 1));
            if (expBounds == null || actBounds == null) {
                problems.add("[" + section + "] line " + (i + 1) + " unparseable bounds:\n"
                        + "      expected: " + expLine + "\n"
                        + "      actual:   " + actLine);
                continue;
            }

            String boundsProblem = compareBounds(expBounds, actBounds);
            if (boundsProblem != null) {
                problems.add("[" + section + "] line " + (i + 1) + " layout bounds out of tolerance (" + boundsProblem + "):\n"
                        + "      node:     " + expPrefix.strip() + "\n"
                        + "      expected: bounds=[" + expBounds[0] + ", " + expBounds[1] + ", " + expBounds[2] + ", " + expBounds[3] + "]\n"
                        + "      actual:   bounds=[" + actBounds[0] + ", " + actBounds[1] + ", " + actBounds[2] + ", " + actBounds[3] + "]");
            }
        }
        if (exp.size() != act.size()) {
            problems.add("[" + section + "] node count differs: expected " + exp.size()
                    + " lines, actual " + act.size() + " lines"
                    + (exp.size() > common
                    ? "\n      first missing expected line " + (common + 1) + ": " + exp.get(common)
                    : "\n      first extra actual line " + (common + 1) + ": " + act.get(common)));
        }
    }

    private static long[] parseBounds(String bracketed) {
        Matcher m = BOUNDS_PATTERN.matcher(bracketed);
        if (!m.matches()) return null;
        return new long[]{
                Long.parseLong(m.group(1)),
                Long.parseLong(m.group(2)),
                Long.parseLong(m.group(3)),
                Long.parseLong(m.group(4))
        };
    }

    private static String compareBounds(long[] exp, long[] act) {
        String[] labels = {"x", "y", "w", "h"};
        for (int i = 0; i < 4; i++) {
            long e = exp[i];
            long a = act[i];
            if (i >= 2) {
                if (e == 0 && a > 1) return labels[i] + " expected 0 but got " + a;
                if (e > 0 && a <= 0) return labels[i] + " collapsed to " + a + " (expected " + e + ")";
            }
            long absTol = i < 2 ? POSITION_ABS_TOLERANCE : SIZE_ABS_TOLERANCE;
            long tol = Math.max(absTol, Math.round(Math.abs(e) * RELATIVE_TOLERANCE));
            if (Math.abs(a - e) > tol) {
                return labels[i] + " expected " + e + " (±" + tol + ") but got " + a;
            }
        }
        return null;
    }

    private static Map<String, List<String>> parseSections(String text) {
        String normalized = text.replace("\r\n", "\n").replace("\r", "\n");
        Map<String, List<String>> sections = new LinkedHashMap<>();
        String current = null;
        List<String> lines = null;
        for (String line : normalized.split("\n", -1)) {
            if (line.startsWith("=== ") && line.endsWith(" ===")) {
                current = line.substring(4, line.length() - 4);
                lines = new ArrayList<>();
                sections.put(current, lines);
            } else if (!line.isBlank()) {
                if (current == null) {
                    current = "<default>";
                    lines = new ArrayList<>();
                    sections.put(current, lines);
                }
                lines.add(line);
            }
        }
        return sections;
    }
}
