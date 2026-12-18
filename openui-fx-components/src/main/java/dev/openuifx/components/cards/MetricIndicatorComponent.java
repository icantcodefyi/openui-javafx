package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.openuifx.components.cards.CardComponents.formatMetricSummary;

/**
 * MetricIndicatorInline and MetricIndicatorWithStrikethrough: a value with subtext. The second also
 * shows the previous value struck through.
 */
public final class MetricIndicatorComponent implements FxComponent {
    private final boolean withStrikethrough;

    public MetricIndicatorComponent(boolean withStrikethrough) {
        this.withStrikethrough = withStrikethrough;
    }

    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox box = new VBox(3);
        update(box, node, ctx);
        return box;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox box)) return false;

        String value = ComponentSupport.str(node.props(), "value", "");
        String subtext = ComponentSupport.str(node.props(), "subtext", "");
        String prevValue = withStrikethrough ? ComponentSupport.str(node.props(), "previousValue", "") : "";
        Map<String, Object> trend = ComponentSupport.asMap(node.props().raw("trend"));

        List<Node> kids = new ArrayList<>();

        Label valLbl = ComponentSupport.part(box, "openui.metric.value", () -> {
            Label l = new Label();
            l.getStyleClass().add("openui-metric-value");
            l.setMinWidth(Region.USE_PREF_SIZE);
            return l;
        });
        ComponentSupport.setText(valLbl, value);
        Label trendBadge = trend.isEmpty() ? null : trendBadge(box, trend);

        if (withStrikethrough && (!prevValue.isEmpty() || !trend.isEmpty())) {
            // Price with strikethrough: crisp stacked two-tier readout so sibling cards align horizontally
            HBox metaRow = ComponentSupport.part(box, "openui.metric.meta", () -> {
                HBox row = new HBox(6);
                row.setAlignment(Pos.CENTER_LEFT);
                return row;
            });
            List<Node> meta = new ArrayList<>(2);
            if (!prevValue.isEmpty()) {
                Text prevText = ComponentSupport.part(box, "openui.metric.prev", () -> {
                    Text t = new Text();
                    t.getStyleClass().add("openui-metric-prev");
                    t.setStrikethrough(true);
                    return t;
                });
                if (!prevValue.equals(prevText.getText())) prevText.setText(prevValue);
                AccessibilitySupport.setAccessibleText(prevText, "was " + prevValue);
                meta.add(prevText);
            }
            if (trendBadge != null) meta.add(trendBadge);
            ComponentSupport.reconcileNodes(metaRow.getChildren(), meta);
            kids.add(valLbl);
            kids.add(metaRow);
        } else {
            FlowPane topRow = ComponentSupport.part(box, "openui.metric.top", () -> {
                FlowPane row = new FlowPane(8, 4);
                row.setAlignment(Pos.CENTER_LEFT);
                return row;
            });
            List<Node> top = new ArrayList<>(2);
            top.add(valLbl);
            if (trendBadge != null) top.add(trendBadge);
            ComponentSupport.reconcileNodes(topRow.getChildren(), top);
            kids.add(topRow);
        }

        if (!subtext.isEmpty()) {
            Label subLbl = ComponentSupport.part(box, "openui.metric.subtext", () -> {
                Label l = new Label();
                l.getStyleClass().add("openui-metric-subtext");
                l.setWrapText(true);
                return l;
            });
            ComponentSupport.setText(subLbl, subtext);
            kids.add(subLbl);
        }
        ComponentSupport.reconcileNodes(box.getChildren(), kids);
        box.setAccessibleRole(AccessibleRole.TEXT);
        AccessibilitySupport.setAccessibleText(box, formatMetricSummary(node.props(), withStrikethrough));
        return true;
    }

    private Label trendBadge(Node owner, Map<String, Object> trend) {
        Label badge = ComponentSupport.part(owner, "openui.metric.trend", () -> {
            Label l = new Label();
            l.setMinWidth(Region.USE_PREF_SIZE);
            return l;
        });
        Label fresh = buildTrendBadge(trend);
        ComponentSupport.setText(badge, fresh.getText());
        boolean down = fresh.getStyleClass().contains("openui-trend-down");
        ComponentSupport.setStyleFlag(badge, "openui-trend-down", down);
        ComponentSupport.setStyleFlag(badge, "openui-trend-up", !down);
        AccessibilitySupport.setAccessibleText(badge, fresh.getAccessibleText());
        return badge;
    }

    private Label buildTrendBadge(Map<String, Object> trend) {
        String dir = ComponentSupport.mapStr(trend, "direction", "up").toLowerCase();
        Double tv = ComponentSupport.toDouble(trend.get("value"));
        String arrow = "down".equals(dir) ? "\u2193 " : "\u2191 ";
        String formatted = tv != null ? ComponentSupport.formatNumber(tv) + "%" : "";
        Label badge = new Label(arrow + formatted);
        badge.getStyleClass().add("down".equals(dir) ? "openui-trend-down" : "openui-trend-up");
        badge.setMinWidth(Region.USE_PREF_SIZE);
        AccessibilitySupport.setAccessibleText(badge, ("down".equals(dir) ? "down " : "up ") + formatted);
        return badge;
    }
}
