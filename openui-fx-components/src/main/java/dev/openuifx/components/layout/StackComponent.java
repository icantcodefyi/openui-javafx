package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import javafx.scene.Node;
import javafx.scene.layout.Pane;

import static dev.openuifx.components.layout.LayoutComponents.createFlexContainer;
import static dev.openuifx.components.layout.LayoutComponents.updateFlexContainer;

/** Stack: a row or column of children, laid out by the flex helpers in {@link LayoutComponents}. */
public final class StackComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        Pane pane = createFlexContainer(node.props(), "column", "m");
        pane.getStyleClass().add("openui-stack");
        updateFlexContainer(pane, node, ctx, "column", "m");
        return pane;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Pane pane)) return false;
        return updateFlexContainer(pane, node, ctx, "column", "m");
    }
}
