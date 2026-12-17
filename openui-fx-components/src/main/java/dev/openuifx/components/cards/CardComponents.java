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
            String layout = ComponentSupport.str(node.props(), "layout", "horizontal").toLowerCase();
            Pane pane = "vertical".equals(layout) ? new VBox(8) : new HBox(10);
            pane.getProperties().put("openui.icontext.layout", layout);
            if (pane instanceof HBox hb) hb.setAlignment(Pos.CENTER_LEFT);
            update(pane, node, ctx);
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Pane pane)) return false;
            String layout = ComponentSupport.str(node.props(), "layout", "horizontal").toLowerCase();
            if (!layout.equals(pane.getProperties().get("openui.icontext.layout"))) return false;

            String iconVariant = ComponentSupport.str(node.props(), "iconVariant", "neutral");
            String iconSize = ComponentSupport.str(node.props(), "iconSize", "m");
            String title = ComponentSupport.str(node.props(), "title", "");
            String subtitle = ComponentSupport.str(node.props(), "subtitle", "");
            boolean bold = ComponentSupport.bool(node.props(), "bold", false);

            double px = IconGlyphs.sizeTokenToPx(iconSize, 18);
            StackPane badge = new StackPane();
            badge.getStyleClass().add("openui-icon-badge");
            ComponentSupport.setVariantClass(badge, "openui-icon-badge-", iconVariant,
                    "neutral", "info", "success", "warning", "danger", "inverted", "filled", "soft");
            UINode iconNode = ComponentSupport.uiChild(node.props(), "icon");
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
                    badge.getChildren().add(rendered);
                }
            } else {
                Node fallbackIcon = IconGlyphs.createIcon("sparkles", null, px);
                AccessibilitySupport.markDecorative(fallbackIcon);
                badge.getChildren().add(fallbackIcon);
            }
            AccessibilitySupport.markDecorative(badge);
            badge.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

            VBox textCol = new VBox(2);
            Label tLbl = new Label(title);
            tLbl.getStyleClass().add("openui-inline-text-sm");
            if (bold) tLbl.getStyleClass().add("openui-inline-bold");
            tLbl.setWrapText(true);
            textCol.getChildren().add(tLbl);
            if (!subtitle.isEmpty()) {
                Label sLbl = new Label(subtitle);
                sLbl.getStyleClass().add("openui-inline-subtext");
                sLbl.setWrapText(true);
                textCol.getChildren().add(sLbl);
            }
            HBox.setHgrow(textCol, Priority.ALWAYS);

            pane.getChildren().setAll(badge, textCol);
            AccessibilitySupport.setAccessibleText(pane, subtitle.isEmpty() ? title : title + ", " + subtitle);
            return true;
        }
    }

    // ── 69. ImageText ────────────────────────────────────────────────────────

    public static final class ImageTextComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            String layout = ComponentSupport.str(node.props(), "layout", "horizontal").toLowerCase();
            Pane pane = "vertical".equals(layout) ? new VBox(8) : new HBox(10);
            pane.getProperties().put("openui.imgtext.layout", layout);
            if (pane instanceof HBox hb) hb.setAlignment(Pos.CENTER_LEFT);
            update(pane, node, ctx);
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Pane pane)) return false;
            String layout = ComponentSupport.str(node.props(), "layout", "horizontal").toLowerCase();
            if (!layout.equals(pane.getProperties().get("openui.imgtext.layout"))) return false;

            String src = ComponentSupport.str(node.props(), "src", "");
            String alt = ComponentSupport.str(node.props(), "alt", "");
            String title = ComponentSupport.str(node.props(), "title", "");
            String subtitle = ComponentSupport.str(node.props(), "subtitle", "");
            boolean bold = ComponentSupport.bool(node.props(), "bold", false);
            double imgSize = ComponentSupport.num(node.props(), "imageSize", 40);

            StackPane img = ContentComponents.buildImageFrame(src,
                    AccessibilitySupport.firstNonBlank(alt, title, "Image"), imgSize, imgSize);
            img.setMinSize(imgSize, imgSize);
            img.setPrefSize(imgSize, imgSize);
            img.setMaxSize(imgSize, imgSize);

            VBox textCol = new VBox(2);
            Label tLbl = new Label(title);
            tLbl.getStyleClass().add("openui-inline-text-sm");
            if (bold) tLbl.getStyleClass().add("openui-inline-bold");
            tLbl.setWrapText(true);
            textCol.getChildren().add(tLbl);
            if (!subtitle.isEmpty()) {
                Label sLbl = new Label(subtitle);
                sLbl.getStyleClass().add("openui-inline-subtext");
                sLbl.setWrapText(true);
                textCol.getChildren().add(sLbl);
            }
            HBox.setHgrow(textCol, Priority.ALWAYS);

            pane.getChildren().setAll(img, textCol);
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

            StackPane img = ContentComponents.buildImageFrame(src,
                    AccessibilitySupport.firstNonBlank(alt, title, "Image"), 260, 150);
            Label tLbl = new Label(title);
            tLbl.getStyleClass().add("openui-inline-text-md");
            if (bold) tLbl.getStyleClass().add("openui-inline-bold");
            tLbl.setWrapText(true);

            List<Node> kids = new ArrayList<>();
            kids.add(img);
            kids.add(tLbl);
            if (!subtitle.isEmpty()) {
                Label sLbl = new Label(subtitle);
                sLbl.getStyleClass().add("openui-inline-subtext");
                sLbl.setWrapText(true);
                kids.add(sLbl);
            }
            box.getChildren().setAll(kids);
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

            Label valLbl = new Label(value);
            valLbl.getStyleClass().add("openui-metric-value");
            valLbl.setMinWidth(Region.USE_PREF_SIZE);

            if (withStrikethrough && (!prevValue.isEmpty() || !trend.isEmpty())) {
                // Price with strikethrough: crisp stacked two-tier readout so sibling cards align horizontally
                HBox metaRow = new HBox(6);
                metaRow.setAlignment(Pos.CENTER_LEFT);
                if (!prevValue.isEmpty()) {
                    Text prevText = new Text(prevValue);
                    prevText.getStyleClass().add("openui-metric-prev");
                    prevText.setStrikethrough(true);
                    AccessibilitySupport.setAccessibleText(prevText, "was " + prevValue);
                    metaRow.getChildren().add(prevText);
                }
                if (!trend.isEmpty()) {
                    metaRow.getChildren().add(buildTrendBadge(trend));
                }
                kids.add(valLbl);
                kids.add(metaRow);
            } else {
                FlowPane topRow = new FlowPane(8, 4);
                topRow.setAlignment(Pos.CENTER_LEFT);
                topRow.getChildren().add(valLbl);
                if (!trend.isEmpty()) {
                    topRow.getChildren().add(buildTrendBadge(trend));
                }
                kids.add(topRow);
            }

            if (!subtext.isEmpty()) {
                Label subLbl = new Label(subtext);
                subLbl.getStyleClass().add("openui-metric-subtext");
                subLbl.setWrapText(true);
                kids.add(subLbl);
            }
            box.getChildren().setAll(kids);
            box.setAccessibleRole(AccessibleRole.TEXT);
            AccessibilitySupport.setAccessibleText(box, formatMetricSummary(node.props(), withStrikethrough));
            return true;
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
            String layout = ComponentSupport.str(node.props(), "layout", "grid").toLowerCase();
            StackPane wrapper = new StackPane();
            wrapper.getProperties().put("openui.cardblock.layout", layout);

            if ("carousel".equals(layout)) {
                HBox track = new HBox(16);
                track.setPadding(new Insets(2, 2, 6, 2));
                ScrollPane sp = new ScrollPane(track);
                sp.getStyleClass().add("openui-carousel-scroll");
                sp.setFitToHeight(true);
                sp.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
                sp.setPannable(true);
                AccessibilitySupport.setAccessibleText(sp, AccessibilitySupport.humanizeName(kind) + " cards carousel");
                wrapper.getChildren().add(sp);
                wrapper.getProperties().put("openui.cardblock.container", track);
            } else {
                ResponsiveGridPane grid = new ResponsiveGridPane(tileWidth, 16, 16);
                grid.getStyleClass().add("openui-card-block-grid");
                wrapper.getChildren().add(grid);
                wrapper.getProperties().put("openui.cardblock.container", grid);
            }
            update(wrapper, node, ctx);
            return wrapper;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof StackPane wrapper)) return false;
            String layout = ComponentSupport.str(node.props(), "layout", "grid").toLowerCase();
            if (!layout.equals(wrapper.getProperties().get("openui.cardblock.layout"))) return false;
            Pane container = (Pane) wrapper.getProperties().get("openui.cardblock.container");
            if (container == null) return false;

            double gap = ComponentSupport.gapPx(node.props().raw("gap"), 16);
            boolean responsive = ComponentSupport.bool(node.props(), "responsive", true);
            boolean isCarousel = container instanceof HBox;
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
            for (UINode item : items) {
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
                        Runnable fireAction = () -> ComponentSupport.dispatchIfPresent(blockAction, ctx);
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
                    imgFrame = ContentComponents.buildImageFrame(bgSrc, effectiveAlt, 232, 110);
                    tile.getProperties().put("openui.ctx.img", imgFrame);
                } else {
                    ContentComponents.updateImageFrame(imgFrame, bgSrc, effectiveAlt, 232, 110);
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
                Region push = new Region();
                AccessibilitySupport.markDecorative(push);
                VBox.setVgrow(push, Priority.ALWAYS);
                kids.add(push);
                Separator sep = new Separator();
                AccessibilitySupport.markDecorative(sep);
                kids.add(sep);

                HBox footerRow = new HBox(10);
                footerRow.setAlignment(Pos.BOTTOM_LEFT);
                Object priceObj = footerMap.get("price");
                if (priceObj instanceof UINode priceNode) {
                    Node p = ctx.render(priceNode);
                    if (p != null) {
                        HBox.setHgrow(p, Priority.ALWAYS);
                        footerRow.getChildren().add(p);
                    }
                }

                Object btnObj = footerMap.get("button");
                if (btnObj instanceof UINode btnNode) {
                    Node b = ctx.render(btnNode);
                    if (b != null) {
                        if (b instanceof Region br) br.setMinWidth(Region.USE_PREF_SIZE);
                        footerRow.getChildren().add(b);
                    }
                }
                kids.add(footerRow);
            }

            tile.getChildren().setAll(kids);
            return true;
        }
    }

    // ── 81/82. VisualCardItem ────────────────────────────────────────────────

    public static final class VisualCardItemComponent implements FxComponent {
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
            StackPane media = ContentComponents.buildImageFrame(bgSrc, effectiveAlt, 260, 140);
            media.setMaxWidth(Double.MAX_VALUE);

            UINode tag = ComponentSupport.uiChild(node.props(), "tag");
            if (tag != null) {
                Node tagNode = ctx.render(tag);
                if (tagNode != null) {
                    if (tagNode instanceof Region r) {
                        r.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
                    }
                    StackPane.setAlignment(tagNode, Pos.TOP_LEFT);
                    StackPane.setMargin(tagNode, new Insets(8));
                    media.getChildren().add(tagNode);
                }
            }
            kids.add(media);

            if (body != null) {
                Node b = ctx.render(body);
                if (b != null) kids.add(b);
            }
            tile.getChildren().setAll(kids);
            return true;
        }
    }
}
