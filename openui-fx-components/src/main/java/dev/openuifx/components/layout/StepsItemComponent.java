package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.MarkdownBuilder;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** StepsItem: one step of a {@link StepsComponent}. */
public final class StepsItemComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox box = new VBox(4);
        update(box, node, ctx);
        return box;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox box)) return false;
        String title = ComponentSupport.str(node.props(), "title");
        Label t = new Label(title);
        t.getStyleClass().add("openui-step-title");
        AccessibilitySupport.markHeading(t, title, 0);
        // react-ui renders details with its MarkDownRenderer, without remark-gfm.
        VBox d = MarkdownBuilder.create(ComponentSupport.str(node.props(), "details"), ctx, false);
        box.getChildren().setAll(t, d);
        return true;
    }
}
