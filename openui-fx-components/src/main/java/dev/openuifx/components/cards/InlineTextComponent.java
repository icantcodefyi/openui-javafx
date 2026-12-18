package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.MarkdownLabel;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Text and BoldText: a value with optional subtext, in plain or bold type. */
public final class InlineTextComponent implements FxComponent {
    private final boolean bold;

    public InlineTextComponent(boolean bold) {
        this.bold = bold;
    }

    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox box = new VBox(2);
        MarkdownLabel valLbl = new MarkdownLabel();
        valLbl.setWrapText(true);
        MarkdownLabel subLbl = new MarkdownLabel();
        subLbl.getStyleClass().add("openui-inline-subtext");
        subLbl.setWrapText(true);
        box.getChildren().addAll(valLbl, subLbl);
        update(box, node, ctx);
        return box;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox box) || box.getChildren().size() < 2) return false;
        if (!(box.getChildren().get(0) instanceof MarkdownLabel valLbl)
                || !(box.getChildren().get(1) instanceof MarkdownLabel subLbl)) return false;

        String variant = ComponentSupport.str(node.props(), "variant", "text");
        String value = ComponentSupport.str(node.props(), "value", "");
        String subtext = ComponentSupport.str(node.props(), "subtext", "");
        String subVariant = ComponentSupport.str(node.props(), "subtextVariant", "text");
        String size = ComponentSupport.str(node.props(), "size", "sm");

        valLbl.setMarkdown(value, ctx);
        ComponentSupport.setVariantClass(valLbl, "openui-inline-text-", size, "xs", "sm", "md", "lg");
        ComponentSupport.setStyleFlag(valLbl, "openui-inline-bold", bold);
        ComponentSupport.setStyleFlag(valLbl, "openui-inline-number", "number".equalsIgnoreCase(variant));

        subLbl.setMarkdown(subtext, ctx);
        subLbl.setVisible(!subtext.isEmpty());
        subLbl.setManaged(!subtext.isEmpty());
        boolean isMetric = "metric".equalsIgnoreCase(subVariant);
        ComponentSupport.setStyleFlag(subLbl, "openui-inline-number",
                "number".equalsIgnoreCase(subVariant) || isMetric);
        String trimmedSub = subtext.trim();
        ComponentSupport.setStyleFlag(subLbl, "openui-metric-positive", isMetric && trimmedSub.startsWith("+"));
        ComponentSupport.setStyleFlag(subLbl, "openui-metric-negative", isMetric && trimmedSub.startsWith("-"));
        box.setAccessibleRole(AccessibleRole.TEXT);
        AccessibilitySupport.setAccessibleText(box, MarkdownLabel.joinPlain(value, subtext));
        return true;
    }
}
