package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.MarkdownLabel;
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
        MarkdownLabel tLbl = ComponentSupport.part(box, "openui.inline.title", () -> {
            MarkdownLabel l = new MarkdownLabel();
            l.getStyleClass().add("openui-inline-text-md");
            l.setWrapText(true);
            return l;
        });
        tLbl.setMarkdown(title, ctx);
        ComponentSupport.setStyleFlag(tLbl, "openui-inline-bold", bold);

        List<Node> kids = new ArrayList<>();
        kids.add(img);
        kids.add(tLbl);
        if (!subtitle.isEmpty()) kids.add(inlineSubtitle(box, subtitle, ctx));
        ComponentSupport.reconcileNodes(box.getChildren(), kids);
        AccessibilitySupport.setAccessibleText(box, MarkdownLabel.joinPlain(title, subtitle));
        return true;
    }
}
