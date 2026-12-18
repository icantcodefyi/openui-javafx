package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.components.cards.CardComponents.extractSummary;
import static dev.openuifx.components.cards.CardComponents.formatStatText;

/** OverviewCardItem: one card of an OverviewCardBlock. */
public final class OverviewCardItemComponent implements FxComponent {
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
