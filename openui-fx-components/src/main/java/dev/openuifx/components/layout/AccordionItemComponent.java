package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

/** AccordionItem: one section of an {@link AccordionComponent}. */
public final class AccordionItemComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox box = new VBox(6);
        update(box, node, ctx);
        return box;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox box)) return false;
        String trigger = ComponentSupport.str(node.props(), "trigger", ComponentSupport.str(node.props(), "value", ""));
        AccessibilitySupport.setAccessibleText(box, trigger);
        ComponentSupport.reconcileChildren(box.getChildren(), ComponentSupport.uiContent(node.props(), "content"), ctx);
        return true;
    }
}
