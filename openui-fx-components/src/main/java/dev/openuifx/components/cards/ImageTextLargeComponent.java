package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.components.cards.CardComponents.imageFrame;
import static dev.openuifx.components.cards.CardComponents.inlineSubtitle;

/** ImageTextLarge: a large image with a title and optional subtitle. */
public final class ImageTextLargeComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox box = new VBox(8);
        update(box, node, ctx);
        return box;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox box)) return false;
        String src = ComponentSupport.str(node.props(), "src", "");
        String alt = ComponentSupport.str(node.props(), "alt", "");
        String title = ComponentSupport.str(node.props(), "title", "");
        String subtitle = ComponentSupport.str(node.props(), "subtitle", "");
        boolean bold = ComponentSupport.bool(node.props(), "bold", false);

        StackPane img = imageFrame(ctx, box, src,
                AccessibilitySupport.firstNonBlank(alt, title, "Image"), 260, 150);
        Label tLbl = ComponentSupport.part(box, "openui.inline.title", () -> {
            Label l = new Label();
            l.getStyleClass().add("openui-inline-text-md");
            l.setWrapText(true);
            return l;
        });
        ComponentSupport.setText(tLbl, title);
        ComponentSupport.setStyleFlag(tLbl, "openui-inline-bold", bold);

        List<Node> kids = new ArrayList<>();
        kids.add(img);
        kids.add(tLbl);
        if (!subtitle.isEmpty()) kids.add(inlineSubtitle(box, subtitle));
        ComponentSupport.reconcileNodes(box.getChildren(), kids);
        AccessibilitySupport.setAccessibleText(box, subtitle.isEmpty() ? title : title + ", " + subtitle);
        return true;
    }
}
