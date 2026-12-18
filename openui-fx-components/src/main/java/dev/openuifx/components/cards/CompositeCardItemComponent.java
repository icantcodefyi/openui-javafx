package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Separator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** CompositeCardItem: one card of a CompositeCardBlock. */
public final class CompositeCardItemComponent implements FxComponent {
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
