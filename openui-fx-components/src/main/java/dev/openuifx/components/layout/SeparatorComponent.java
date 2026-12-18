package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Separator;

/** Separator: a horizontal or vertical rule. */
public final class SeparatorComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        Separator sep = new Separator();
        sep.getStyleClass().add("openui-separator");
        update(sep, node, ctx);
        return sep;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Separator sep)) return false;
        String orient = ComponentSupport.str(node.props(), "orientation", "horizontal");
        boolean vertical = "vertical".equalsIgnoreCase(orient);
        sep.setOrientation(vertical ? Orientation.VERTICAL : Orientation.HORIZONTAL);
        boolean decorative = ComponentSupport.bool(node.props(), "decorative", true);
        if (decorative) {
            AccessibilitySupport.markDecorative(sep);
        } else {
            sep.setFocusTraversable(false);
            sep.setAccessibleRoleDescription("separator");
            AccessibilitySupport.setAccessibleText(sep, vertical ? "Vertical separator" : "Horizontal separator");
        }
        return true;
    }
}
