package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.components.cards.CardComponents.addRendered;
import static dev.openuifx.components.cards.CardComponents.extractSummary;
import static dev.openuifx.components.cards.CardComponents.formatStatText;

/** SnippetCardItem: one card of a SnippetCardBlock. */
public final class SnippetCardItemComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        HBox tile = CardComponents.cardTile(new HBox(12));
        tile.setAlignment(Pos.CENTER_LEFT);
        update(tile, node, ctx);
        PlotterMotion.animateEntrance(tile, ctx);
        return tile;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof HBox tile)) return false;
        List<Node> kids = new ArrayList<>();
        UINode lhs = ComponentSupport.uiChild(node.props(), "lhs");
        Node l = addRendered(kids, lhs, ctx);
        if (l != null) HBox.setHgrow(l, Priority.ALWAYS);
        UINode rhs = ComponentSupport.uiChild(node.props(), "rhs");
        addRendered(kids, rhs, ctx);
        ComponentSupport.reconcileNodes(tile.getChildren(), kids);
        tile.setAccessibleRole(AccessibleRole.TEXT);
        AccessibilitySupport.setAccessibleText(tile, formatStatText(extractSummary(lhs), extractSummary(rhs)));
        return true;
    }
}
