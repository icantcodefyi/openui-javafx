package dev.openuifx.components.cards;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.content.ContentComponents;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.support.PlotterMotion;
import dev.openuifx.components.support.ResponsiveGridPane;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * All 17 Card Building Block and Card Block components:
 * Building blocks (7): Text, BoldText, IconText, ImageText, ImageTextLarge,
 *                      MetricIndicatorInline, MetricIndicatorWithStrikethrough
 * Card blocks and items (10): SnippetCardBlock, SnippetCardItem, OverviewCardBlock, OverviewCardItem,
 *                           ContextCardBlock, ContextCardItem, CompositeCardBlock, CompositeCardItem,
 *                           VisualCardBlock, VisualCardItem.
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

    // ── Shared Stat/KPI accessible summary helpers ───────────────────────────

    private static String formatStatText(String label, String value) {
        boolean hasLabel = label != null && !label.isBlank();
        boolean hasValue = value != null && !value.isBlank();
        if (hasLabel && hasValue) return label.trim() + ": " + value.trim();
        if (hasLabel) return label.trim();
        if (hasValue) return value.trim();
        return "";
    }

    private static String extractSummary(UINode node) {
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

    private static String formatMetricSummary(Props props, boolean withStrikethrough) {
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

    // ── 66. Text & 67. BoldText ──────────────────────────────────────────────

    public static final class InlineTextComponent implements FxComponent {
        private final boolean bold;

        public InlineTextComponent(boolean bold) {
            this.bold = bold;
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(2);
            Label valLbl = new Label();
            valLbl.setWrapText(true);
            Label subLbl = new Label();
            subLbl.getStyleClass().add("openui-inline-subtext");
            subLbl.setWrapText(true);
            box.getChildren().addAll(valLbl, subLbl);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box) || box.getChildren().size() < 2) return false;
            Label valLbl = (Label) box.getChildren().get(0);
            Label subLbl = (Label) box.getChildren().get(1);

            String variant = ComponentSupport.str(node.props(), "variant", "text");
            String value = ComponentSupport.str(node.props(), "value", "");
            String subtext = ComponentSupport.str(node.props(), "subtext", "");
            String subVariant = ComponentSupport.str(node.props(), "subtextVariant", "text");
            String size = ComponentSupport.str(node.props(), "size", "sm");

            valLbl.setText(value);
            ComponentSupport.setVariantClass(valLbl, "openui-inline-text-", size, "xs", "sm", "md", "lg");
            ComponentSupport.setStyleFlag(valLbl, "openui-inline-bold", bold);
            ComponentSupport.setStyleFlag(valLbl, "openui-inline-number", "number".equalsIgnoreCase(variant));

            subLbl.setText(subtext);
            subLbl.setVisible(!subtext.isEmpty());
            subLbl.setManaged(!subtext.isEmpty());
            boolean isMetric = "metric".equalsIgnoreCase(subVariant);
            ComponentSupport.setStyleFlag(subLbl, "openui-inline-number",
                    "number".equalsIgnoreCase(subVariant) || isMetric);
            String trimmedSub = subtext.trim();
            ComponentSupport.setStyleFlag(subLbl, "openui-metric-positive", isMetric && trimmedSub.startsWith("+"));
            ComponentSupport.setStyleFlag(subLbl, "openui-metric-negative", isMetric && trimmedSub.startsWith("-"));
            box.setAccessibleRole(AccessibleRole.TEXT);
            AccessibilitySupport.setAccessibleText(box, subtext.isEmpty() ? value : value + ", " + subtext);
            return true;
        }
    }

    // ── 68. IconText ─────────────────────────────────────────────────────────

    public static final class IconTextComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            String layout = ComponentSupport.str(node.props(), "layout", "horizontal");
            Pane pane = "vertical".equalsIgnoreCase(layout) ? new VBox(8) : new HBox(10);
            if (pane instanceof HBox hb) hb.setAlignment(Pos.CENTER_LEFT);
            update(pane, node, ctx);
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Pane pane)) return false;
            String layout = ComponentSupport.str(node.props(), "layout", "horizontal");
            if ((pane instanceof VBox) != "vertical".equalsIgnoreCase(layout)) return false;

            String iconVariant = ComponentSupport.str(node.props(), "iconVariant", "neutral");
            String iconSize = ComponentSupport.str(node.props(), "iconSize", "m");
            String title = ComponentSupport.str(node.props(), "title", "");
            String subtitle = ComponentSupport.str(node.props(), "subtitle", "");
            boolean bold = ComponentSupport.bool(node.props(), "bold", false);

            double px = IconGlyphs.sizeTokenToPx(iconSize, 18);
            StackPane badge = ComponentSupport.part(pane, "openui.icontext.badge", () -> {
                StackPane b = new StackPane();
                b.getStyleClass().add("openui-icon-badge");
                AccessibilitySupport.markDecorative(b);
                b.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
                return b;
            });
            ComponentSupport.setVariantClass(badge, "openui-icon-badge-", iconVariant,
                    "neutral", "info", "success", "warning", "danger", "inverted", "filled", "soft");
            UINode iconNode = ComponentSupport.uiChild(node.props(), "icon");
            Node icon = null;
            if (iconNode != null) {
                Node rendered = ctx.render(iconNode);
                if (rendered instanceof StackPane sp) {
                    IconGlyphs.updateIcon(sp,
                            ComponentSupport.str(iconNode.props(), "name", ""),
                            ComponentSupport.strOrNull(iconNode.props(), "category"),
                            px);
                }
                if (rendered != null) {
                    AccessibilitySupport.markDecorative(rendered);
                    icon = rendered;
                }
            } else {
                Object fallback = pane.getProperties().get("openui.icontext.fallback");
                if (!(fallback instanceof Node f) || !Double.valueOf(px).equals(pane.getProperties().get("openui.icontext.fallbackPx"))) {
                    Node fresh = IconGlyphs.createIcon("sparkles", null, px);
                    AccessibilitySupport.markDecorative(fresh);
                    pane.getProperties().put("openui.icontext.fallback", fresh);
                    pane.getProperties().put("openui.icontext.fallbackPx", px);
                    icon = fresh;
                } else {
                    icon = f;
                }
            }
            ComponentSupport.reconcileNodes(badge.getChildren(), icon == null ? List.of() : List.of(icon));

            VBox textCol = inlineTextColumn(pane, title, subtitle, bold, "openui-inline-text-sm");

            ComponentSupport.reconcileNodes(pane.getChildren(), List.of(badge, textCol));
            AccessibilitySupport.setAccessibleText(pane, subtitle.isEmpty() ? title : title + ", " + subtitle);
            return true;
        }
    }

    /** Title and optional subtitle column, kept on {@code owner} and patched each frame. */
    private static VBox inlineTextColumn(Node owner, String title, String subtitle, boolean bold, String titleClass) {
        VBox textCol = ComponentSupport.part(owner, "openui.inline.textcol", () -> {
            VBox col = new VBox(2);
            HBox.setHgrow(col, Priority.ALWAYS);
            return col;
        });
        Label tLbl = ComponentSupport.part(owner, "openui.inline.title", () -> {
            Label l = new Label();
            l.getStyleClass().add(titleClass);
            l.setWrapText(true);
            return l;
        });
        ComponentSupport.setText(tLbl, title);
        ComponentSupport.setStyleFlag(tLbl, "openui-inline-bold", bold);
        List<Node> kids = new ArrayList<>(2);
        kids.add(tLbl);
        if (!subtitle.isEmpty()) {
            Label sLbl = inlineSubtitle(owner, subtitle);
            kids.add(sLbl);
        }
        ComponentSupport.reconcileNodes(textCol.getChildren(), kids);
        return textCol;
    }

    private static Label inlineSubtitle(Node owner, String subtitle) {
        Label sLbl = ComponentSupport.part(owner, "openui.inline.subtitle", () -> {
            Label l = new Label();
            l.getStyleClass().add("openui-inline-subtext");
            l.setWrapText(true);
            return l;
        });
        ComponentSupport.setText(sLbl, subtitle);
        return sLbl;
    }

    private static StackPane imageFrame(RenderContext ctx, Node owner, String src, String alt, double width, double height) {
        StackPane frame = ComponentSupport.part(owner, "openui.inline.image", () -> {
            StackPane f = new StackPane();
            f.getStyleClass().add("openui-image-frame");
            f.setAlignment(Pos.CENTER);
            return f;
        });
        ContentComponents.updateImageFrame(frame, src, alt, width, height, ctx);
        return frame;
    }

    // ── 69. ImageText ────────────────────────────────────────────────────────

    public static final class ImageTextComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            String layout = ComponentSupport.str(node.props(), "layout", "horizontal");
            Pane pane = "vertical".equalsIgnoreCase(layout) ? new VBox(8) : new HBox(10);
            if (pane instanceof HBox hb) hb.setAlignment(Pos.CENTER_LEFT);
            update(pane, node, ctx);
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Pane pane)) return false;
            String layout = ComponentSupport.str(node.props(), "layout", "horizontal");
            if ((pane instanceof VBox) != "vertical".equalsIgnoreCase(layout)) return false;

            String src = ComponentSupport.str(node.props(), "src", "");
            String alt = ComponentSupport.str(node.props(), "alt", "");
            String title = ComponentSupport.str(node.props(), "title", "");
            String subtitle = ComponentSupport.str(node.props(), "subtitle", "");
            boolean bold = ComponentSupport.bool(node.props(), "bold", false);
            double imgSize = ComponentSupport.num(node.props(), "imageSize", 40);

            StackPane img = imageFrame(ctx, pane, src,
                    AccessibilitySupport.firstNonBlank(alt, title, "Image"), imgSize, imgSize);
            img.setMinSize(imgSize, imgSize);
            img.setPrefSize(imgSize, imgSize);
            img.setMaxSize(imgSize, imgSize);

            VBox textCol = inlineTextColumn(pane, title, subtitle, bold, "openui-inline-text-sm");

            ComponentSupport.reconcileNodes(pane.getChildren(), List.of(img, textCol));
            AccessibilitySupport.setAccessibleText(pane, subtitle.isEmpty() ? title : title + ", " + subtitle);
            return true;
        }
    }

    // ── 70. ImageTextLarge ───────────────────────────────────────────────────

    public static final class ImageTextLargeComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String src = ComponentSupport.str(node.props(), "src", "");
            String alt = ComponentSupport.str(node.props(), "alt", "");
            String title = ComponentSupport.str(node.props(), "title", "");
            String subtitle = ComponentSupport.str(node.props(), "subtitle", "");
            boolean bold = ComponentSupport.bool(node.props(), "bold", false);

            StackPane img = imageFrame(ctx, box, src,
                    AccessibilitySupport.firstNonBlank(alt, title, "Image"), 260, 150);
            Label tLbl = ComponentSupport.part(box, "openui.inline.title", () -> {
                Label l = new Label();
                l.getStyleClass().add("openui-inline-text-md");
                l.setWrapText(true);
                return l;
            });
            ComponentSupport.setText(tLbl, title);
            ComponentSupport.setStyleFlag(tLbl, "openui-inline-bold", bold);

            List<Node> kids = new ArrayList<>();
            kids.add(img);
            kids.add(tLbl);
            if (!subtitle.isEmpty()) kids.add(inlineSubtitle(box, subtitle));
            ComponentSupport.reconcileNodes(box.getChildren(), kids);
            AccessibilitySupport.setAccessibleText(box, subtitle.isEmpty() ? title : title + ", " + subtitle);
            return true;
        }
    }

    // ── 71. MetricIndicatorInline & 72. MetricIndicatorWithStrikethrough ─────

    public static final class MetricIndicatorComponent implements FxComponent {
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

    // ── Shared CardBlock container (grid or horizontal carousel) ─────────────

    public static final class CardBlockComponent implements FxComponent {
        private final String kind;
        private final double tileWidth;

        public CardBlockComponent(String kind, double tileWidth) {
            this.kind = kind;
            this.tileWidth = tileWidth;
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            StackPane wrapper = new StackPane();
            install(wrapper, ComponentSupport.str(node.props(), "layout", "grid").toLowerCase());
            update(wrapper, node, ctx);
            return wrapper;
        }

        /** Put a grid or a carousel track in the wrapper; a layout change swaps it in place. */
        private Pane install(StackPane wrapper, String layout) {
            Pane container;
            if ("carousel".equals(layout)) {
                HBox track = new HBox(16);
                track.setPadding(new Insets(2, 2, 6, 2));
                ScrollPane sp = new ScrollPane(track);
                sp.getStyleClass().add("openui-carousel-scroll");
                sp.setFitToHeight(true);
                sp.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
                sp.setPannable(true);
                AccessibilitySupport.setAccessibleText(sp, AccessibilitySupport.humanizeName(kind) + " cards carousel");
                wrapper.getChildren().setAll(sp);
                container = track;
            } else {
                ResponsiveGridPane grid = new ResponsiveGridPane(tileWidth, 16, 16);
                grid.getStyleClass().add("openui-card-block-grid");
                wrapper.getChildren().setAll(grid);
                container = grid;
            }
            wrapper.getProperties().put("openui.cardblock.container", container);
            return container;
        }

        /** Upstream's label and item context for a click on one card, by card kind. */
        private Map<String, Object> itemContext(UINode item, int index, String[] label) {
            Props p = item.props();
            var context = new LinkedHashMap<String, Object>();
            String id = ComponentSupport.strOrNull(p, "id");
            context.put("itemIndex", index);
            context.put("itemId", id);
            String fallback = Character.toUpperCase(kind.charAt(0)) + kind.substring(1) + " card " + (index + 1);
            switch (kind) {
                case "snippet" -> {
                    UINode lhs = ComponentSupport.uiChild(p, "lhs");
                    UINode rhs = ComponentSupport.uiChild(p, "rhs");
                    String title = text(lhs, "title");
                    context.put("itemTitle", title);
                    context.put("itemSubtitle", text(lhs, "subtitle"));
                    context.put("itemValue", text(rhs, "value"));
                    label[0] = title != null ? title : id != null ? id : fallback;
                }
                case "overview" -> {
                    UINode top = ComponentSupport.uiChild(p, "top");
                    UINode bottom = ComponentSupport.uiChild(p, "bottom");
                    String title = text(top, "title") != null ? text(top, "title") : text(top, "value");
                    context.put("itemTitle", title);
                    context.put("itemSubtitle", text(top, "subtitle") != null ? text(top, "subtitle") : text(top, "subtext"));
                    context.put("itemMetricValue", bottom == null ? null : bottom.props().raw("value"));
                    label[0] = title != null ? title : id != null ? id : fallback;
                }
                case "context" -> {
                    UINode tag = ComponentSupport.uiChild(p, "title");
                    String title = tag != null ? ComponentSupport.str(tag.props(), "text", "") : ComponentSupport.str(p, "title", "");
                    context.put("itemTitle", title);
                    context.put("itemBody", ComponentSupport.strOrNull(p, "body"));
                    context.put("itemBgColor", ComponentSupport.strOrNull(p, "bgColor"));
                    context.put("itemBgImageSrc", ComponentSupport.strOrNull(p, "bgImageSrc"));
                    context.put("itemBgImageAlt", ComponentSupport.strOrNull(p, "bgImageAlt"));
                    label[0] = AccessibilitySupport.firstNonBlank(title, id, fallback);
                }
                case "composite" -> {
                    UINode header = ComponentSupport.uiChild(p, "header");
                    String title = text(header, "title") != null ? text(header, "title") : text(header, "value");
                    String alt = text(header, "alt");
                    context.put("itemHeaderTitle", title);
                    context.put("itemHeaderSubtitle", text(header, "subtitle") != null ? text(header, "subtitle") : text(header, "subtext"));
                    context.put("itemHeaderAlt", alt);
                    context.put("itemBodyCount", ComponentSupport.uiChildren(p, "body").size());
                    Map<String, Object> footer = ComponentSupport.asMap(p.raw("footer"));
                    context.put("itemFooterPrice", footer.get("price") instanceof UINode price ? price.props().raw("value") : null);
                    context.put("itemFooterButtonLabel", footer.get("button") instanceof UINode button ? text(button, "label") : null);
                    label[0] = AccessibilitySupport.firstNonBlank(title, alt, id, fallback);
                }
                default -> {
                    UINode body = ComponentSupport.uiChild(p, "body");
                    UINode tag = ComponentSupport.uiChild(p, "tag");
                    String value = text(body, "value");
                    String tagText = text(tag, "text");
                    context.put("itemTag", tagText);
                    context.put("itemBody", value);
                    context.put("itemBodySubtext", text(body, "subtext"));
                    context.put("itemBgImageSrc", ComponentSupport.strOrNull(p, "bgImageSrc"));
                    context.put("itemBgImageAlt", ComponentSupport.strOrNull(p, "bgImageAlt"));
                    label[0] = AccessibilitySupport.firstNonBlank(value, tagText, id, fallback);
                }
            }
            return context;
        }

        private static String text(UINode node, String key) {
            return node == null ? null : ComponentSupport.strOrNull(node.props(), key);
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof StackPane wrapper)) return false;
            String layout = ComponentSupport.str(node.props(), "layout", "grid").toLowerCase();
            Pane container = (Pane) wrapper.getProperties().get("openui.cardblock.container");
            if (container == null) return false;

            double gap = ComponentSupport.gapPx(node.props().raw("gap"), 16);
            boolean responsive = ComponentSupport.bool(node.props(), "responsive", true);
            boolean isCarousel = container instanceof HBox;
            if (isCarousel != "carousel".equals(layout)) {
                container = install(wrapper, layout);
                isCarousel = !isCarousel;
            }
            if (container instanceof ResponsiveGridPane rgp) {
                rgp.setHgap(gap);
                rgp.setVgap(gap);
                rgp.setFixedColumns(responsive ? 0 : 2);
            } else if (container instanceof HBox hb) {
                hb.setSpacing(gap);
            }

            ActionRef blockAction = node.props().action("action");
            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            List<Node> rendered = new ArrayList<>(items.size());
            for (int index = 0; index < items.size(); index++) {
                UINode item = items.get(index);
                Node card = ctx.render(item);
                if (card != null) {
                    if (card instanceof Region r) {
                        if (isCarousel) {
                            r.setPrefWidth(tileWidth);
                        } else {
                            r.setPrefWidth(Region.USE_COMPUTED_SIZE);
                            r.setMaxWidth(Double.MAX_VALUE);
                        }
                    }
                    if (blockAction != null) {
                        ComponentSupport.setStyleFlag(card, "openui-card-tile-clickable", true);
                        card.setFocusTraversable(true);
                        card.setAccessibleRole(AccessibleRole.BUTTON);
                        if (card.getAccessibleText() == null || card.getAccessibleText().isBlank()) {
                            AccessibilitySupport.setAccessibleText(card,
                                    AccessibilitySupport.firstNonBlank(extractSummary(item), "Select card"));
                        }
                        String[] label = new String[1];
                        Map<String, Object> context = itemContext(item, index, label);
                        Runnable fireAction = () -> {
                            if (!ctx.isStreaming()) ctx.dispatch(blockAction, label[0], context);
                        };
                        card.setOnMouseClicked(e -> fireAction.run());
                        AccessibilitySupport.installKeyboardActivation(card, fireAction);
                    } else {
                        ComponentSupport.setStyleFlag(card, "openui-card-tile-clickable", false);
                        card.setFocusTraversable(false);
                        card.setOnMouseClicked(null);
                        card.setOnKeyPressed(null);
                    }
                    rendered.add(card);
                }
            }
            ComponentSupport.reconcileNodes(container.getChildren(), rendered);
            ComponentSupport.applyStreamingState(wrapper, ctx);
            return true;
        }
    }

    // ── 73/74. SnippetCardItem ───────────────────────────────────────────────

    public static final class SnippetCardItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            HBox tile = new HBox(12);
            tile.getStyleClass().add("openui-card-tile");
            tile.setAlignment(Pos.CENTER_LEFT);
            tile.setMaxWidth(Double.MAX_VALUE);
            update(tile, node, ctx);
            PlotterMotion.animateEntrance(tile, ctx);
            return tile;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof HBox tile)) return false;
            List<Node> kids = new ArrayList<>();
            UINode lhs = ComponentSupport.uiChild(node.props(), "lhs");
            if (lhs != null) {
                Node l = ctx.render(lhs);
                if (l != null) {
                    HBox.setHgrow(l, Priority.ALWAYS);
                    kids.add(l);
                }
            }
            UINode rhs = ComponentSupport.uiChild(node.props(), "rhs");
            if (rhs != null) {
                Node r = ctx.render(rhs);
                if (r != null) kids.add(r);
            }
            ComponentSupport.reconcileNodes(tile.getChildren(), kids);
            tile.setAccessibleRole(AccessibleRole.TEXT);
            AccessibilitySupport.setAccessibleText(tile, formatStatText(extractSummary(lhs), extractSummary(rhs)));
            return true;
        }
    }

    // ── 75/76. OverviewCardItem ──────────────────────────────────────────────

    public static final class OverviewCardItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox tile = new VBox(10);
            tile.getStyleClass().add("openui-card-tile");
            tile.setMaxWidth(Double.MAX_VALUE);
            update(tile, node, ctx);
            PlotterMotion.animateEntrance(tile, ctx);
            return tile;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox tile)) return false;
            List<Node> kids = new ArrayList<>();
            UINode top = ComponentSupport.uiChild(node.props(), "top");
            if (top != null) {
                Node t = ctx.render(top);
                if (t != null) kids.add(t);
            }
            UINode bottom = ComponentSupport.uiChild(node.props(), "bottom");
            if (bottom != null) {
                Node b = ctx.render(bottom);
                if (b != null) kids.add(b);
            }
            ComponentSupport.reconcileNodes(tile.getChildren(), kids);
            tile.setAccessibleRole(AccessibleRole.TEXT);
            AccessibilitySupport.setAccessibleText(tile, formatStatText(extractSummary(top), extractSummary(bottom)));
            return true;
        }
    }

    // ── 77/78. ContextCardItem ───────────────────────────────────────────────

    public static final class ContextCardItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox tile = new VBox(8);
            tile.getStyleClass().add("openui-card-tile");
            tile.setMaxWidth(Double.MAX_VALUE);
            update(tile, node, ctx);
            PlotterMotion.animateEntrance(tile, ctx);
            return tile;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox tile)) return false;
            String bgColor = ComponentSupport.str(node.props(), "bgColor", "");
            ComponentSupport.setStyleFlag(tile, "openui-card-tile-gray", "gray".equalsIgnoreCase(bgColor));

            List<Node> kids = new ArrayList<>();
            String bgSrc = ComponentSupport.str(node.props(), "bgImageSrc", "");
            UINode titleNode = ComponentSupport.uiChild(node.props(), "title");
            String titleStr = titleNode == null ? ComponentSupport.str(node.props(), "title", "") : "";
            if (!bgSrc.isEmpty()) {
                String bgAlt = ComponentSupport.str(node.props(), "bgImageAlt", "");
                String effectiveAlt = AccessibilitySupport.firstNonBlank(bgAlt, titleStr, extractSummary(titleNode), "Card image");
                StackPane imgFrame = (StackPane) tile.getProperties().get("openui.ctx.img");
                if (imgFrame == null) {
                    imgFrame = ContentComponents.buildImageFrame(bgSrc, effectiveAlt, 232, 110, ctx);
                    tile.getProperties().put("openui.ctx.img", imgFrame);
                } else {
                    ContentComponents.updateImageFrame(imgFrame, bgSrc, effectiveAlt, 232, 110, ctx);
                }
                kids.add(imgFrame);
            }

            if (titleNode != null) {
                Node tn = ctx.render(titleNode);
                if (tn != null) kids.add(tn);
            } else if (!titleStr.isEmpty()) {
                Label lbl = (Label) tile.getProperties().get("openui.ctx.titleLbl");
                if (lbl == null) {
                    lbl = new Label();
                    lbl.getStyleClass().add("openui-card-header-title");
                    lbl.setWrapText(true);
                    tile.getProperties().put("openui.ctx.titleLbl", lbl);
                }
                if (!titleStr.equals(lbl.getText())) lbl.setText(titleStr);
                AccessibilitySupport.markHeading(lbl, titleStr, 0);
                kids.add(lbl);
            }

            String body = ComponentSupport.str(node.props(), "body", "");
            if (!body.isEmpty()) {
                VBox md = (VBox) tile.getProperties().get("openui.ctx.md");
                if (md == null) {
                    md = MarkdownBuilder.create(body, ctx);
                    tile.getProperties().put("openui.ctx.md", md);
                } else {
                    MarkdownBuilder.update(md, body, ctx);
                }
                kids.add(md);
            }
            ComponentSupport.reconcileNodes(tile.getChildren(), kids);
            return true;
        }
    }

    // ── 79/80. CompositeCardItem ─────────────────────────────────────────────

    public static final class CompositeCardItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox tile = new VBox(10);
            tile.getStyleClass().add("openui-card-tile");
            tile.setMaxWidth(Double.MAX_VALUE);
            update(tile, node, ctx);
            PlotterMotion.animateEntrance(tile, ctx);
            return tile;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox tile)) return false;
            List<Node> kids = new ArrayList<>();

            UINode header = ComponentSupport.uiChild(node.props(), "header");
            if (header != null) {
                Node h = ctx.render(header);
                if (h != null) kids.add(h);
            }

            for (UINode bItem : ComponentSupport.uiChildren(node.props(), "body")) {
                Node bn = ctx.render(bItem);
                if (bn != null) kids.add(bn);
            }

            Map<String, Object> footerMap = ComponentSupport.asMap(node.props().raw("footer"));
            if (!footerMap.isEmpty()) {
                Region push = ComponentSupport.part(tile, "openui.carditem.push", () -> {
                    Region r = new Region();
                    AccessibilitySupport.markDecorative(r);
                    VBox.setVgrow(r, Priority.ALWAYS);
                    return r;
                });
                kids.add(push);
                Separator sep = ComponentSupport.part(tile, "openui.carditem.sep", () -> {
                    Separator s = new Separator();
                    AccessibilitySupport.markDecorative(s);
                    return s;
                });
                kids.add(sep);

                HBox footerRow = ComponentSupport.part(tile, "openui.carditem.footer", () -> {
                    HBox row = new HBox(10);
                    row.setAlignment(Pos.BOTTOM_LEFT);
                    return row;
                });
                List<Node> footer = new ArrayList<>(2);
                Object priceObj = footerMap.get("price");
                if (priceObj instanceof UINode priceNode) {
                    Node p = ctx.render(priceNode);
                    if (p != null) {
                        HBox.setHgrow(p, Priority.ALWAYS);
                        footer.add(p);
                    }
                }

                Object btnObj = footerMap.get("button");
                if (btnObj instanceof UINode btnNode) {
                    Node b = ctx.render(btnNode);
                    if (b != null) {
                        if (b instanceof Region br) br.setMinWidth(Region.USE_PREF_SIZE);
                        footer.add(b);
                    }
                }
                ComponentSupport.reconcileNodes(footerRow.getChildren(), footer);
                kids.add(footerRow);
            }

            ComponentSupport.reconcileNodes(tile.getChildren(), kids);
            return true;
        }
    }

    // ── 81/82. VisualCardItem ────────────────────────────────────────────────

    public static final class VisualCardItemComponent implements FxComponent {
        private static final Insets TAG_MARGIN = new Insets(8);

        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox tile = new VBox(8);
            tile.getStyleClass().add("openui-card-tile");
            tile.setMaxWidth(Double.MAX_VALUE);
            update(tile, node, ctx);
            PlotterMotion.animateEntrance(tile, ctx);
            return tile;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox tile)) return false;
            List<Node> kids = new ArrayList<>();

            String bgSrc = ComponentSupport.str(node.props(), "bgImageSrc", "");
            String bgAlt = ComponentSupport.str(node.props(), "bgImageAlt", "");
            UINode body = ComponentSupport.uiChild(node.props(), "body");
            String effectiveAlt = AccessibilitySupport.firstNonBlank(bgAlt, extractSummary(body), "Preview");
            StackPane media = imageFrame(ctx, tile, bgSrc, effectiveAlt, 260, 140);
            media.setMaxWidth(Double.MAX_VALUE);

            // The tag overlays the image frame; updateImageFrame only replaces its own layers.
            UINode tag = ComponentSupport.uiChild(node.props(), "tag");
            Node tagNode = tag == null ? null : ctx.render(tag);
            Object previousTag = media.getProperties().get("openui.visual.tag");
            if (previousTag instanceof Node prev && prev != tagNode) media.getChildren().remove(prev);
            if (tagNode != null) {
                if (tagNode instanceof Region r) {
                    r.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
                }
                StackPane.setAlignment(tagNode, Pos.TOP_LEFT);
                if (!TAG_MARGIN.equals(StackPane.getMargin(tagNode))) StackPane.setMargin(tagNode, TAG_MARGIN);
                var layers = media.getChildren();
                if (layers.isEmpty() || layers.get(layers.size() - 1) != tagNode) {
                    layers.remove(tagNode);
                    layers.add(tagNode);
                }
                media.getProperties().put("openui.visual.tag", tagNode);
            } else {
                media.getProperties().remove("openui.visual.tag");
            }
            kids.add(media);

            if (body != null) {
                Node b = ctx.render(body);
                if (b != null) kids.add(b);
            }
            ComponentSupport.reconcileNodes(tile.getChildren(), kids);
            return true;
        }
    }
}
