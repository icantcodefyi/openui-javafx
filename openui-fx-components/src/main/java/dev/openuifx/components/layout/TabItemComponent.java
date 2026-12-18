package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

/** TabItem: one tab of a {@link TabsComponent}. */
public final class TabItemComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox box = new VBox(8);
        update(box, node, ctx);
        return box;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox box)) return false;
        box.setAccessibleRole(AccessibleRole.TAB_ITEM);
        String trigger = ComponentSupport.str(node.props(), "trigger", ComponentSupport.str(node.props(), "value", ""));
        AccessibilitySupport.setAccessibleText(box, trigger);
        ComponentSupport.reconcileChildren(box.getChildren(), ComponentSupport.uiContent(node.props(), "content"), ctx);
        return true;
    }
}
