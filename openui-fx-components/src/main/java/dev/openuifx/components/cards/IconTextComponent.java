package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.MarkdownLabel;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;

import static dev.openuifx.components.cards.CardComponents.inlineTextColumn;

/** IconText: an icon with a title and optional subtitle. */
public final class IconTextComponent implements FxComponent {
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

        VBox textCol = inlineTextColumn(pane, title, subtitle, bold, "openui-inline-text-sm", ctx);

        ComponentSupport.reconcileNodes(pane.getChildren(), List.of(badge, textCol));
        AccessibilitySupport.setAccessibleText(pane, MarkdownLabel.joinPlain(title, subtitle));
        return true;
    }
}
