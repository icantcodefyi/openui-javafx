package dev.openuifx.components.content;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.layout.LayoutComponents;
import dev.openuifx.components.support.MarkdownLabel;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.CodeBlockView;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.support.PlotterMotion;
import dev.openuifx.components.support.ViewportVBox;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Content components (11):
 * Card, CardHeader, TextContent, MarkDownRenderer, Callout, TextCallout,
 * Image, ImageBlock, ImageGallery, CodeBlock, InlineHeader.
 */
public final class ContentComponents {

    private ContentComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Card", new CardComponent());
        registry.register("CardHeader", new CardHeaderComponent());
        registry.register("TextContent", new TextContentComponent());
        registry.register("MarkDownRenderer", new MarkDownRendererComponent());
        registry.register("Callout", new CalloutComponent());
        registry.register("TextCallout", new TextCalloutComponent());
        registry.register("Image", new ImageComponent());
        registry.register("ImageBlock", new ImageBlockComponent());
        registry.register("ImageGallery", new ImageGalleryComponent());
        registry.register("CodeBlock", new CodeBlockComponent());
        registry.register("InlineHeader", new InlineHeaderComponent());
    }

    // ── 11. Card ─────────────────────────────────────────────────────────────

    public static final class CardComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            StackPane frame = new StackPane();
            frame.getStyleClass().add("openui-card");
            frame.setMaxWidth(Double.MAX_VALUE);

            Pane inner = newInner(node);

            PlotterMotion.DraftingOverlay overlay = new PlotterMotion.DraftingOverlay();

            frame.getChildren().addAll(inner, overlay);
            frame.getProperties().put("openui.card.inner", inner);
            frame.getProperties().put("openui.card.overlay", overlay);
            // A card of text, such as a header and a paragraph, has no focus stops, so a long column of
            // them may detach the cards outside the scene as it does for labels. Its rows can change
            // through bound state without the card updating, so the test reads them each time.
            ViewportVBox.setTextOnly(frame, () -> {
                Pane current = (Pane) frame.getProperties().get("openui.card.inner");
                List<Node> rows = current instanceof ViewportVBox column ? column.getLogicalChildren() : current.getChildren();
                for (Node row : rows) if (!ViewportVBox.isTextOnly(row)) return false;
                return true;
            });
            update(frame, node, ctx);
            overlay.playEntrance(inner, ctx);
            return frame;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof StackPane frame)) return false;
            Pane inner = (Pane) frame.getProperties().get("openui.card.inner");
            PlotterMotion.DraftingOverlay overlay = (PlotterMotion.DraftingOverlay) frame.getProperties().get("openui.card.overlay");
            if (inner == null || overlay == null) return false;

            String variant = ComponentSupport.str(node.props(), "variant", "card").toLowerCase(Locale.ROOT);
            ComponentSupport.setVariantClass(frame, "openui-card-", variant, "card", "sunk", "clear");
            boolean showChrome = "card".equals(variant);
            if (overlay.isVisible() != showChrome) {
                overlay.setVisible(showChrome);
            }

            if (!LayoutComponents.updateFlexContainer(inner, node, ctx, "column", "m")) {
                Pane nextInner = newInner(node);
                LayoutComponents.updateFlexContainer(nextInner, node, ctx, "column", "m");
                frame.getProperties().put("openui.card.inner", nextInner);
                frame.getChildren().setAll(nextInner, overlay);
                inner = nextInner;
            }

            // In horizontal header cards, suppress the bottom divider on direct CardHeader children
            boolean isRow = "row".equalsIgnoreCase(ComponentSupport.str(node.props(), "direction", "column"));
            List<Node> innerChildren = inner instanceof ViewportVBox vvb ? vvb.getLogicalChildren() : inner.getChildren();
            for (Node child : innerChildren) {
                if (child.getStyleClass().contains("openui-card-header")) {
                    ComponentSupport.setStyleFlag(child, "openui-card-header-row", isRow);
                }
            }
            return true;
        }

        private static Pane newInner(UINode node) {
            Pane inner = LayoutComponents.createFlexContainer(node.props(), "column");
            inner.getStyleClass().add("openui-card-inner");
            inner.setMaxWidth(Double.MAX_VALUE);
            return inner;
        }
    }

    // ── 12. CardHeader ───────────────────────────────────────────────────────

    public static final class CardHeaderComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(3);
            box.getStyleClass().add("openui-card-header");
            Label title = new Label();
            title.getStyleClass().add("openui-card-header-title");
            title.setWrapText(true);
            Label subtitle = new Label();
            subtitle.getStyleClass().add("openui-card-header-subtitle");
            subtitle.setWrapText(true);
            box.getChildren().addAll(title, subtitle);
            ViewportVBox.setTextOnly(box, true);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box) || box.getChildren().size() < 2) return false;
            Label title = (Label) box.getChildren().get(0);
            Label subtitle = (Label) box.getChildren().get(1);
            String t = ComponentSupport.str(node.props(), "title", "");
            String s = ComponentSupport.str(node.props(), "subtitle", "");
            if (Objects.equals(box.getProperties().get("openui.ch.t"), t)
                    && Objects.equals(box.getProperties().get("openui.ch.s"), s)) {
                return true;
            }
            box.getProperties().put("openui.ch.t", t);
            box.getProperties().put("openui.ch.s", s);
            if (!Objects.equals(title.getText(), t)) title.setText(t);
            boolean hasT = !t.isEmpty();
            if (title.isManaged() != hasT) title.setManaged(hasT);
            if (title.isVisible() != hasT) title.setVisible(hasT);
            AccessibilitySupport.markHeading(title, t, 0);
            if (!Objects.equals(subtitle.getText(), s)) subtitle.setText(s);
            boolean hasS = !s.isEmpty();
            if (subtitle.isManaged() != hasS) subtitle.setManaged(hasS);
            if (subtitle.isVisible() != hasS) subtitle.setVisible(hasS);
            subtitle.setAccessibleRole(AccessibleRole.TEXT);
            AccessibilitySupport.setAccessibleText(subtitle, s);
            return true;
        }
    }

    // ── 13. TextContent ──────────────────────────────────────────────────────

    /** Size tokens shared by TextContent in the standard and chat libraries. */
    public static final String[] TEXT_SIZES = {"small", "default", "large", "small-heavy", "large-heavy"};

    /** Text block. The upstream component renders its text as markdown, so this does too. */
    public static final class TextContentComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            // react-ui renders TextContent with remark-gfm and remark-breaks: a single newline breaks the line.
            VBox box = MarkdownBuilder.create("", ctx, true);
            MarkdownBuilder.setLineBreaks(box, true);
            box.getStyleClass().add("openui-text-content");
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box) || !box.getStyleClass().contains("openui-text-content")) return false;
            String text = ComponentSupport.str(node.props(), "text", "");
            MarkdownBuilder.update(box, text, ctx);
            ViewportVBox.setTextOnly(box, textOnly(box));
            box.setAccessibleRole(AccessibleRole.TEXT);
            AccessibilitySupport.setAccessibleText(box, text);
            String size = ComponentSupport.str(node.props(), "size", "default");
            ComponentSupport.setVariantClass(box, "openui-text-", size, TEXT_SIZES);
            return true;
        }
    }

    /** Whether rendered markdown holds only text: no links, citations, scrollers or other controls. */
    private static boolean textOnly(Node node) {
        if (node.isFocusTraversable() || node.getStyleClass().contains("openui-md-citation")) return false;
        if (node instanceof Control && !(node instanceof Label)) return false;
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) if (!textOnly(child)) return false;
        }
        return true;
    }

    // ── 14. MarkDownRenderer ─────────────────────────────────────────────────

    public static final class MarkDownRendererComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            // react-ui's MarkDownRenderer parses CommonMark without remark-gfm.
            VBox box = MarkdownBuilder.create(ComponentSupport.str(node.props(), "textMarkdown", ""), ctx, false);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            MarkdownBuilder.update(box, ComponentSupport.str(node.props(), "textMarkdown", ""), ctx);
            String variant = ComponentSupport.str(node.props(), "variant", "clear");
            ComponentSupport.setVariantClass(box, "openui-markdown-", variant, "clear", "card", "sunk");
            return true;
        }
    }

    // ── 15. Callout ──────────────────────────────────────────────────────────

    public static final class CalloutComponent implements FxComponent {
        private final CalloutRenderer impl = new CalloutRenderer();

        @Override
        public Node create(UINode node, RenderContext ctx) {
            return impl.create(node, ctx);
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            return impl.update(existing, node, ctx);
        }
    }

    // ── 16. TextCallout ──────────────────────────────────────────────────────

    public static final class TextCalloutComponent implements FxComponent {
        /** The white space HTML folds into one space in ordinary text. */
        private static final Pattern PLAIN_SPACE = Pattern.compile("[ \\t\\n\\r\\f]+");

        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(3);
            box.getStyleClass().add("openui-text-callout");
            Label title = new Label();
            title.getStyleClass().add("openui-callout-title");
            title.setWrapText(true);
            // react-ui shows the description as plain text in a span: no Markdown, and HTML's white-space
            // rules fold line breaks and runs of spaces into one space.
            Label desc = new Label();
            desc.getStyleClass().add("openui-text-callout-desc");
            desc.setWrapText(true);
            desc.setMinHeight(Region.USE_PREF_SIZE);
            box.getChildren().addAll(title, desc);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box) || box.getChildren().size() < 2
                    || !(box.getChildren().get(0) instanceof Label)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "neutral").toLowerCase();
            ComponentSupport.setVariantClass(box, "openui-text-callout-", variant,
                    "neutral", "info", "warning", "success", "danger");
            box.setAccessibleRoleDescription(("danger".equals(variant) || "warning".equals(variant))
                    ? variant + " alert" : variant + " callout");
            // The variant shows as colour and is read out through the role description; the renderer
            // adds no words the model did not write.
            if (!(box.getChildren().get(1) instanceof Label desc)) return false;
            Label title = (Label) box.getChildren().get(0);
            String t = ComponentSupport.str(node.props(), "title", "");
            String d = PLAIN_SPACE.matcher(ComponentSupport.str(node.props(), "description", "")).replaceAll(" ").strip();
            title.setText(t);
            title.setManaged(!t.isEmpty());
            title.setVisible(!t.isEmpty());
            AccessibilitySupport.setAccessibleText(title, t);
            ComponentSupport.setText(desc, d);
            AccessibilitySupport.setAccessibleText(desc, d);
            desc.setManaged(!d.isEmpty());
            desc.setVisible(!d.isEmpty());
            return true;
        }
    }

    // ── 17. Image ────────────────────────────────────────────────────────────

    public static StackPane buildImageFrame(String src, String alt, double prefWidth, double maxHeight, RenderContext ctx) {
        return ImageFrames.buildImageFrame(src, alt, prefWidth, maxHeight, ctx);
    }

    public static void updateImageFrame(StackPane frame, String src, String alt, double prefWidth, double maxHeight, RenderContext ctx) {
        ImageFrames.updateImageFrame(frame, src, alt, prefWidth, maxHeight, ctx);
    }

    public static final class ImageComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            return buildImageFrame(
                    ComponentSupport.str(node.props(), "src", ""),
                    ComponentSupport.str(node.props(), "alt", ""),
                    320, 220, ctx
            );
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof StackPane frame)) return false;
            updateImageFrame(frame,
                    ComponentSupport.str(node.props(), "src", ""),
                    ComponentSupport.str(node.props(), "alt", ""),
                    320, 220, ctx);
            return true;
        }
    }

    // ── 18. ImageBlock ───────────────────────────────────────────────────────

    public static final class ImageBlockComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            StackPane frame = ImageFrames.emptyImageFrame();
            Label caption = new Label();
            caption.getStyleClass().add("openui-image-caption");
            caption.setWrapText(true);
            box.getChildren().addAll(frame, caption);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box) || box.getChildren().size() < 2) return false;
            StackPane frame = (StackPane) box.getChildren().get(0);
            Label caption = (Label) box.getChildren().get(1);
            String src = ComponentSupport.str(node.props(), "src", "");
            String alt = ComponentSupport.str(node.props(), "alt", "");
            updateImageFrame(frame, src, alt, 480, 300, ctx);
            caption.setText(alt);
            caption.setManaged(!alt.isEmpty());
            caption.setVisible(!alt.isEmpty());
            return true;
        }
    }

    // ── 19. ImageGallery ─────────────────────────────────────────────────────

    public static final class ImageGalleryComponent implements FxComponent {
        private final ImageGalleryRenderer impl = new ImageGalleryRenderer();

        @Override
        public Node create(UINode node, RenderContext ctx) {
            return impl.create(node, ctx);
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            return impl.update(existing, node, ctx);
        }
    }

    // ── 20. CodeBlock ────────────────────────────────────────────────────────

    public static final class CodeBlockComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = CodeBlockView.create();
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            return existing instanceof VBox box && CodeBlockView.update(box,
                    ComponentSupport.str(node.props(), "language", "text"),
                    ComponentSupport.str(node.props(), "codeString", ""));
        }
    }

    // ── 21. InlineHeader ─────────────────────────────────────────────────────

    public static final class InlineHeaderComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(2);
            box.getStyleClass().add("openui-inline-header");
            MarkdownLabel heading = new MarkdownLabel();
            heading.getStyleClass().add("openui-inline-header-heading");
            heading.setWrapText(true);
            MarkdownLabel desc = new MarkdownLabel();
            desc.getStyleClass().add("openui-inline-header-desc");
            desc.setWrapText(true);
            box.getChildren().addAll(heading, desc);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box) || box.getChildren().size() < 2) return false;
            if (!(box.getChildren().get(0) instanceof MarkdownLabel heading)
                    || !(box.getChildren().get(1) instanceof MarkdownLabel desc)) return false;
            heading.setMarkdown(ComponentSupport.str(node.props(), "heading", ""), ctx);
            desc.setMarkdown(ComponentSupport.str(node.props(), "description", ""), ctx);
            String h = heading.getText();
            String d = desc.getText();
            if (Objects.equals(box.getProperties().get("openui.ih.h"), h)
                    && Objects.equals(box.getProperties().get("openui.ih.d"), d)) {
                return true;
            }
            box.getProperties().put("openui.ih.h", h);
            box.getProperties().put("openui.ih.d", d);
            AccessibilitySupport.markHeading(heading, h, 0);
            boolean hasD = !desc.getMarkdown().isEmpty();
            if (desc.isManaged() != hasD) desc.setManaged(hasD);
            if (desc.isVisible() != hasD) desc.setVisible(hasD);
            desc.setAccessibleRole(AccessibleRole.TEXT);
            AccessibilitySupport.setAccessibleText(desc, d);
            return true;
        }
    }
}
