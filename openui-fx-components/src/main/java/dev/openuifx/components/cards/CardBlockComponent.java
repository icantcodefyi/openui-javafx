package dev.openuifx.components.cards;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.ResponsiveGridPane;
import javafx.geometry.Insets;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.openuifx.components.cards.CardComponents.extractSummary;

/** The five *CardBlock components: their card items in a grid or a sideways carousel. */
public final class CardBlockComponent implements FxComponent {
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
