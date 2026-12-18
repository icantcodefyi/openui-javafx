package dev.openuifx.components.cards;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.content.ContentComponents;
import dev.openuifx.components.support.MarkdownLabel;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * All 17 Card Building Block and Card Block components:
 * Building blocks (7): Text, BoldText, IconText, ImageText, ImageTextLarge,
 *                      MetricIndicatorInline, MetricIndicatorWithStrikethrough
 * Card blocks and items (10): SnippetCardBlock, SnippetCardItem, OverviewCardBlock, OverviewCardItem,
 *                           ContextCardBlock, ContextCardItem, CompositeCardBlock, CompositeCardItem,
 *                           VisualCardBlock, VisualCardItem.
 * Each component lives in its own class in this package. This class registers them and holds the
 * summary and text-column helpers they share.
 */
public final class CardComponents {

    private CardComponents() {}

    public static void register(ComponentRegistry registry) {
        // Building blocks (7)
        registry.register("Text", new InlineTextComponent(false));
        registry.register("BoldText", new InlineTextComponent(true));
        registry.register("IconText", new IconTextComponent());
        registry.register("ImageText", new ImageTextComponent());
        registry.register("ImageTextLarge", new ImageTextLargeComponent());
        registry.register("MetricIndicatorInline", new MetricIndicatorComponent(false));
        registry.register("MetricIndicatorWithStrikethrough", new MetricIndicatorComponent(true));

        // Card blocks & items (10)
        registry.register("SnippetCardBlock", new CardBlockComponent("snippet", 220));
        registry.register("SnippetCardItem", new SnippetCardItemComponent());
        registry.register("OverviewCardBlock", new CardBlockComponent("overview", 200));
        registry.register("OverviewCardItem", new OverviewCardItemComponent());
        registry.register("ContextCardBlock", new CardBlockComponent("context", 240));
        registry.register("ContextCardItem", new ContextCardItemComponent());
        registry.register("CompositeCardBlock", new CardBlockComponent("composite", 280));
        registry.register("CompositeCardItem", new CompositeCardItemComponent());
        registry.register("VisualCardBlock", new CardBlockComponent("visual", 240));
        registry.register("VisualCardItem", new VisualCardItemComponent());
    }

    // ── Card items ───────────────────────────────────────────────────────────

    /** Styles {@code box} as the tile a *CardItem draws its card in. */
    static <T extends Pane> T cardTile(T box) {
        box.getStyleClass().add("openui-card-tile");
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    /** Renders {@code child}, if any, and adds it to {@code kids}. Returns the node, or null. */
    static Node addRendered(List<Node> kids, UINode child, RenderContext ctx) {
        Node rendered = child == null ? null : ctx.render(child);
        if (rendered != null) kids.add(rendered);
        return rendered;
    }

    // ── Shared Stat/KPI accessible summary helpers ───────────────────────────

    static String formatStatText(String label, String value) {
        boolean hasLabel = label != null && !label.isBlank();
        boolean hasValue = value != null && !value.isBlank();
        if (hasLabel && hasValue) return label.trim() + ": " + value.trim();
        if (hasLabel) return label.trim();
        if (hasValue) return value.trim();
        return "";
    }

    static String extractSummary(UINode node) {
        if (node == null || node.props() == null) return "";
        Props p = node.props();
        return switch (node.type()) {
            case "IconText", "ImageText", "ImageTextLarge" ->
                    AccessibilitySupport.firstNonBlank(ComponentSupport.str(p, "title", ""), ComponentSupport.str(p, "subtitle", ""));
            case "Text", "BoldText" -> {
                String val = ComponentSupport.str(p, "value", "");
                String sub = ComponentSupport.str(p, "subtext", "");
                yield sub.isBlank() ? val : (val.isBlank() ? sub : val + " (" + sub + ")");
            }
            case "MetricIndicatorInline", "MetricIndicatorWithStrikethrough" -> formatMetricSummary(p, "MetricIndicatorWithStrikethrough".equals(node.type()));
            case "Tag" -> ComponentSupport.str(p, "text", "");
            case "TextContent" -> ComponentSupport.str(p, "text", "");
            case "OverviewCardItem" -> formatStatText(
                    extractSummary(ComponentSupport.uiChild(p, "top")),
                    extractSummary(ComponentSupport.uiChild(p, "bottom")));
            case "SnippetCardItem" -> formatStatText(
                    extractSummary(ComponentSupport.uiChild(p, "lhs")),
                    extractSummary(ComponentSupport.uiChild(p, "rhs")));
            case "ContextCardItem" -> {
                UINode tNode = ComponentSupport.uiChild(p, "title");
                String title = tNode != null ? extractSummary(tNode) : ComponentSupport.str(p, "title", "");
                yield AccessibilitySupport.firstNonBlank(title, ComponentSupport.str(p, "body", ""));
            }
            case "CompositeCardItem" -> extractSummary(ComponentSupport.uiChild(p, "header"));
            case "VisualCardItem" -> AccessibilitySupport.firstNonBlank(
                    extractSummary(ComponentSupport.uiChild(p, "body")),
                    ComponentSupport.str(p, "bgImageAlt", ""));
            default -> AccessibilitySupport.firstNonBlank(
                    ComponentSupport.str(p, "title", ""),
                    ComponentSupport.str(p, "value", ""),
                    ComponentSupport.str(p, "text", ""));
        };
    }

    static String formatMetricSummary(Props props, boolean withStrikethrough) {
        String value = ComponentSupport.str(props, "value", "");
        String subtext = ComponentSupport.str(props, "subtext", "");
        String prevValue = withStrikethrough ? ComponentSupport.str(props, "previousValue", "") : "";
        Map<String, Object> trend = ComponentSupport.asMap(props.raw("trend"));

        List<String> parts = new ArrayList<>();
        if (!value.isBlank()) parts.add(value);
        if (!prevValue.isBlank()) parts.add("was " + prevValue);
        if (!trend.isEmpty()) {
            String dir = ComponentSupport.mapStr(trend, "direction", "up").toLowerCase();
            Double tv = ComponentSupport.toDouble(trend.get("value"));
            String trendText = ("down".equals(dir) ? "down" : "up")
                    + (tv != null ? " " + ComponentSupport.formatNumber(tv) + "%" : "");
            parts.add(trendText);
        }
        if (!subtext.isBlank()) parts.add(subtext);
        return String.join(", ", parts);
    }

    /** The row or column an IconText or ImageText lays out in, from its {@code layout} argument. */
    static Pane layoutPane(UINode node) {
        if (isVertical(node)) return new VBox(8);
        HBox row = new HBox(10);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Whether {@code pane} still suits the node's layout; a change of layout rebuilds it. */
    static boolean fitsLayout(Pane pane, UINode node) {
        return (pane instanceof VBox) == isVertical(node);
    }

    private static boolean isVertical(UINode node) {
        return "vertical".equalsIgnoreCase(ComponentSupport.str(node.props(), "layout", "horizontal"));
    }

    /** Title and optional subtitle column, kept on {@code owner} and patched each frame. */
    static VBox inlineTextColumn(Node owner, String title, String subtitle, boolean bold, String titleClass, RenderContext ctx) {
        VBox textCol = ComponentSupport.part(owner, "openui.inline.textcol", () -> {
            VBox col = new VBox(2);
            HBox.setHgrow(col, Priority.ALWAYS);
            return col;
        });
        List<Node> kids = new ArrayList<>(2);
        kids.add(inlineTitle(owner, title, bold, titleClass, ctx));
        if (!subtitle.isEmpty()) {
            Label sLbl = inlineSubtitle(owner, subtitle, ctx);
            kids.add(sLbl);
        }
        ComponentSupport.reconcileNodes(textCol.getChildren(), kids);
        return textCol;
    }

    static Label inlineTitle(Node owner, String title, boolean bold, String titleClass, RenderContext ctx) {
        MarkdownLabel tLbl = ComponentSupport.part(owner, "openui.inline.title", () -> {
            MarkdownLabel l = new MarkdownLabel();
            l.getStyleClass().add(titleClass);
            l.setWrapText(true);
            return l;
        });
        tLbl.setMarkdown(title, ctx);
        ComponentSupport.setStyleFlag(tLbl, "openui-inline-bold", bold);
        return tLbl;
    }

    static Label inlineSubtitle(Node owner, String subtitle, RenderContext ctx) {
        MarkdownLabel sLbl = ComponentSupport.part(owner, "openui.inline.subtitle", () -> {
            MarkdownLabel l = new MarkdownLabel();
            l.getStyleClass().add("openui-inline-subtext");
            l.setWrapText(true);
            return l;
        });
        sLbl.setMarkdown(subtitle, ctx);
        return sLbl;
    }

    static StackPane imageFrame(RenderContext ctx, Node owner, String src, String alt, double width, double height) {
        StackPane frame = ComponentSupport.part(owner, "openui.inline.image", () -> {
            StackPane f = new StackPane();
            f.getStyleClass().add("openui-image-frame");
            f.setAlignment(Pos.CENTER);
            return f;
        });
        ContentComponents.updateImageFrame(frame, src, alt, width, height, ctx);
        return frame;
    }
}
