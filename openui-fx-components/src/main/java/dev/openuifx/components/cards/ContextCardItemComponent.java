package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.content.ContentComponents;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.support.PlotterMotion;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.components.cards.CardComponents.extractSummary;

/** ContextCardItem: one card of a ContextCardBlock. */
public final class ContextCardItemComponent implements FxComponent {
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
                // react-ui's InlineMarkdownRenderer parses the body with remark-gfm.
                md = MarkdownBuilder.create(body, ctx, true);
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
