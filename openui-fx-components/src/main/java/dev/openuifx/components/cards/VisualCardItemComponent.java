package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.components.cards.CardComponents.extractSummary;
import static dev.openuifx.components.cards.CardComponents.imageFrame;

/** VisualCardItem: one card of a VisualCardBlock. */
public final class VisualCardItemComponent implements FxComponent {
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
