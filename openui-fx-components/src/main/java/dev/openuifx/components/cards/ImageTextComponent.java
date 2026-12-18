package dev.openuifx.components.cards;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.MarkdownLabel;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;

import static dev.openuifx.components.cards.CardComponents.imageFrame;
import static dev.openuifx.components.cards.CardComponents.inlineTextColumn;

/** ImageText: an image with a title and optional subtitle. */
public final class ImageTextComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        Pane pane = CardComponents.layoutPane(node);
        update(pane, node, ctx);
        return pane;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Pane pane) || !CardComponents.fitsLayout(pane, node)) return false;

        String src = ComponentSupport.str(node.props(), "src", "");
        String alt = ComponentSupport.str(node.props(), "alt", "");
        String title = ComponentSupport.str(node.props(), "title", "");
        String subtitle = ComponentSupport.str(node.props(), "subtitle", "");
        boolean bold = ComponentSupport.bool(node.props(), "bold", false);
        double imgSize = ComponentSupport.num(node.props(), "imageSize", 40);

        StackPane img = imageFrame(ctx, pane, src,
                AccessibilitySupport.firstNonBlank(alt, title, "Image"), imgSize, imgSize);
        img.setMinSize(imgSize, imgSize);
        img.setPrefSize(imgSize, imgSize);
        img.setMaxSize(imgSize, imgSize);

        VBox textCol = inlineTextColumn(pane, title, subtitle, bold, "openui-inline-text-sm", ctx);

        ComponentSupport.reconcileNodes(pane.getChildren(), List.of(img, textCol));
        AccessibilitySupport.setAccessibleText(pane, MarkdownLabel.joinPlain(title, subtitle));
        return true;
    }
}
