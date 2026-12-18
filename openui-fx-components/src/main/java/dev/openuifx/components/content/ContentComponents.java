package dev.openuifx.components.content;

import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.layout.LayoutComponents;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.BoundedDialog;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.support.PlotterMotion;
import dev.openuifx.components.support.ResponsiveGridPane;
import dev.openuifx.components.support.ViewportVBox;
import javafx.animation.PauseTransition;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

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

            Pane inner = LayoutComponents.createFlexContainer(node.props(), "column", "m");
            inner.getStyleClass().add("openui-card-inner");
            inner.setMaxWidth(Double.MAX_VALUE);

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
                Pane nextInner = LayoutComponents.createFlexContainer(node.props(), "column", "m");
                nextInner.getStyleClass().add("openui-card-inner");
                nextInner.setMaxWidth(Double.MAX_VALUE);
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

    private static final class CalloutState {
        PauseTransition dismissTimer;
        Binding binding;

        void stop() {
            if (dismissTimer != null) dismissTimer.stop();
            dismissTimer = null;
            binding = null;
        }
    }

    public static final class CalloutComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            HBox box = new HBox(10);
            box.getStyleClass().add("openui-callout");
            box.setAlignment(Pos.TOP_LEFT);

            StackPane iconSlot = new StackPane();
            iconSlot.setAlignment(Pos.TOP_LEFT);
            iconSlot.setPadding(new Insets(1, 0, 0, 0));

            Label title = new Label();
            title.getStyleClass().add("openui-callout-title");
            title.setWrapText(true);

            // react-ui renders the description with its MarkDownRenderer, without remark-gfm.
            VBox desc = MarkdownBuilder.create("", ctx, false);
            desc.getStyleClass().add("openui-callout-desc");

            VBox body = new VBox(3, title, desc);
            HBox.setHgrow(body, Priority.ALWAYS);

            box.getChildren().addAll(iconSlot, body);
            CalloutState state = new CalloutState();
            box.getProperties().put("openui.callout.state", state);
            box.sceneProperty().addListener((obs, oldScene, scene) -> {
                if (state.dismissTimer == null) return;
                if (scene == null) state.dismissTimer.stop();
                else state.dismissTimer.playFromStart();
            });
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof HBox box) || box.getChildren().size() < 2) return false;
            CalloutState state = (CalloutState) box.getProperties().get("openui.callout.state");

            String variant = ComponentSupport.str(node.props(), "variant", "info").toLowerCase();
            ComponentSupport.setVariantClass(box, "openui-callout-", variant,
                    "info", "warning", "error", "success", "neutral");
            box.setAccessibleRoleDescription(("error".equals(variant) || "warning".equals(variant))
                    ? variant + " alert" : variant + " callout");

            String iconName = switch (variant) {
                case "success" -> "circle-check";
                case "warning" -> "alert-triangle";
                case "error" -> "alert-circle";
                default -> "info";
            };
            StackPane iconSlot = (StackPane) box.getChildren().get(0);
            if (!Objects.equals(iconSlot.getProperties().get("openui.callout.icon"), iconName)) {
                iconSlot.getProperties().put("openui.callout.icon", iconName);
                if (!iconSlot.getChildren().isEmpty() && iconSlot.getChildren().get(0) instanceof StackPane existingIcon) {
                    IconGlyphs.updateIcon(existingIcon, iconName, null, 18);
                } else {
                    Node calloutIcon = IconGlyphs.createIcon(iconName, null, 18);
                    AccessibilitySupport.markDecorative(calloutIcon);
                    iconSlot.getChildren().setAll(calloutIcon);
                }
            }

            VBox body = (VBox) box.getChildren().get(1);
            Label title = (Label) body.getChildren().get(0);
            VBox desc = (VBox) body.getChildren().get(1);

            String t = ComponentSupport.str(node.props(), "title", "");
            title.setText(t);
            title.setManaged(!t.isEmpty());
            title.setVisible(!t.isEmpty());
            AccessibilitySupport.setAccessibleText(title, t);
            MarkdownBuilder.update(desc, ComponentSupport.str(node.props(), "description", ""), ctx);

            // Reactive visible binding + 3s auto-dismiss
            Binding visBinding = node.props().binding("visible");
            boolean visible = true;
            if (visBinding != null) {
                visible = ComponentSupport.isTruthy(ctx.read(visBinding));
            } else if (node.props().has("visible")) {
                visible = ComponentSupport.isTruthy(node.props().raw("visible"));
            }

            if (!visible || ctx.isStreaming() || visBinding == null) {
                state.stop();
            } else if (!visBinding.equals(state.binding)) {
                state.stop();
                state.binding = visBinding;
                state.dismissTimer = new PauseTransition(Duration.seconds(3));
                state.dismissTimer.setOnFinished(e -> ctx.write(visBinding, false));
                if (box.getScene() != null) state.dismissTimer.play();
            }

            box.setVisible(visible);
            box.setManaged(visible);
            return true;
        }
    }

    // ── 16. TextCallout ──────────────────────────────────────────────────────

    public static final class TextCalloutComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(3);
            box.getStyleClass().add("openui-text-callout");
            Label title = new Label();
            title.getStyleClass().add("openui-callout-title");
            title.setWrapText(true);
            // react-ui shows the description as plain text. CommonMark is the closer of the two parsers.
            VBox desc = MarkdownBuilder.create("", ctx, false);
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
            Label title = (Label) box.getChildren().get(0);
            VBox desc = (VBox) box.getChildren().get(1);
            String t = ComponentSupport.str(node.props(), "title", "");
            String d = ComponentSupport.str(node.props(), "description", "");
            title.setText(t);
            title.setManaged(!t.isEmpty());
            title.setVisible(!t.isEmpty());
            AccessibilitySupport.setAccessibleText(title, t);
            MarkdownBuilder.update(desc, d, ctx);
            desc.setManaged(!d.isEmpty());
            desc.setVisible(!d.isEmpty());
            return true;
        }
    }

    // ── 17. Image ────────────────────────────────────────────────────────────

    public static StackPane buildImageFrame(String src, String alt, double prefWidth, double maxHeight, RenderContext ctx) {
        StackPane frame = new StackPane();
        frame.getStyleClass().add("openui-image-frame");
        frame.setAlignment(Pos.CENTER);
        updateImageFrame(frame, src, alt, prefWidth, maxHeight, ctx);
        return frame;
    }

    public static void updateImageFrame(StackPane frame, String src, String alt, double prefWidth, double maxHeight, RenderContext ctx) {
        String accessibleAlt = AccessibilitySupport.firstNonBlank(alt, "Image");
        frame.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
        AccessibilitySupport.setAccessibleText(frame, accessibleAlt);

        // Keep the same bounding box through download, error and decode.
        // ImageView preserves the intrinsic aspect ratio inside this box.
        if (maxHeight > 0) {
            frame.setMinHeight(maxHeight);
            frame.setPrefHeight(maxHeight);
            frame.setMaxHeight(maxHeight);
        }
        boolean streaming = ctx.isStreaming();
        boolean truncated = ctx.isTruncated(src);
        Object prevSrc = frame.getProperties().get("openui.img.src");
        Object prevAlt = frame.getProperties().get("openui.img.alt");
        Object prevStreaming = frame.getProperties().get("openui.img.streaming");
        Object prevTruncated = frame.getProperties().put("openui.img.truncated", truncated);
        if (Objects.equals(prevSrc, src) && Objects.equals(prevAlt, alt)
                && Objects.equals(prevTruncated, truncated)
                && Objects.equals(prevStreaming, streaming) && !frame.getChildren().isEmpty()) {
            return;
        }
        frame.getProperties().put("openui.img.src", src);
        frame.getProperties().put("openui.img.alt", alt);
        frame.getProperties().put("openui.img.streaming", streaming);

        if (streaming && Boolean.TRUE.equals(prevStreaming) && !frame.getChildren().isEmpty()) {
            return;
        }

        Image img = streaming ? null : ComponentSupport.loadImageAsync(src, ctx);
        // No invented status. An image that cannot load shows the model's alt text, as a browser does.
        String fallback = alt == null ? "" : alt.trim();
        Label status = new Label(!streaming && img == null ? fallback : "");
        status.setWrapText(true);
        status.getStyleClass().add("openui-image-caption");
        status.setFocusTraversable(false);
        Node placeholderIcon = IconGlyphs.createIcon("image", null, 24);
        AccessibilitySupport.markDecorative(placeholderIcon);
        VBox placeholder = new VBox(6, placeholderIcon);
        if (maxHeight >= 80 && !fallback.isEmpty()) placeholder.getChildren().add(status);
        placeholder.setAlignment(Pos.CENTER);
        placeholder.getStyleClass().add("openui-image-placeholder");
        if (maxHeight < 80) placeholder.setPadding(Insets.EMPTY);

        if (img == null) {
            AccessibilitySupport.setAccessibleHelp(frame, streaming ? null : "Image unavailable");
            frame.getChildren().setAll(placeholder);
            return;
        }

        ImageView view = new ImageView(img);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
        AccessibilitySupport.setAccessibleText(view, accessibleAlt);
        if (prefWidth > 0) {
            frame.setMinWidth(0);
            frame.setPrefWidth(prefWidth);
            view.fitWidthProperty().bind(Bindings.min(prefWidth, frame.widthProperty()));
        }
        if (maxHeight > 0) view.setFitHeight(maxHeight);

        Rectangle clip = new Rectangle();
        clip.setArcWidth(0);
        clip.setArcHeight(0);
        clip.widthProperty().bind(view.fitWidthProperty());
        clip.heightProperty().bind(view.fitHeightProperty());
        view.setClip(clip);

        // Hide placeholder once loaded; show placeholder on error
        Runnable syncVisibility = () -> {
            boolean ready = !img.isError() && img.getProgress() >= 1.0 && img.getWidth() > 0;
            view.setVisible(ready);
            placeholder.setVisible(!ready);
            if (img.isError()) {
                status.setText(fallback);
                AccessibilitySupport.setAccessibleHelp(frame, "Image unavailable");
            } else {
                AccessibilitySupport.setAccessibleHelp(frame, ready ? null : "Image loading");
            }
        };
        img.progressProperty().addListener((obs, o, n) -> syncVisibility.run());
        img.errorProperty().addListener((obs, o, n) -> syncVisibility.run());
        syncVisibility.run();

        frame.getChildren().setAll(placeholder, view);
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
            StackPane frame = new StackPane();
            frame.getStyleClass().add("openui-image-frame");
            frame.setAlignment(Pos.CENTER);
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
        @Override
        public Node create(UINode node, RenderContext ctx) {
            ResponsiveGridPane grid = new ResponsiveGridPane(220, 12, 12);
            grid.getStyleClass().add("openui-image-gallery");
            update(grid, node, ctx);
            return grid;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof ResponsiveGridPane grid)) return false;
            List<Object> raw = node.props().list("images");
            @SuppressWarnings("unchecked")
            List<GalleryTile> pool = (List<GalleryTile>) grid.getProperties()
                    .computeIfAbsent("openui.gallery.tiles", k -> new ArrayList<GalleryTile>());
            while (pool.size() > raw.size()) pool.remove(pool.size() - 1);
            List<Node> tiles = new ArrayList<>(raw.size());
            for (int idx = 0; idx < raw.size(); idx++) {
                Object item = raw.get(idx);
                Map<String, Object> m = ComponentSupport.asMap(item);
                String src = ComponentSupport.mapStr(m, "src", "");
                String alt = ComponentSupport.mapStr(m, "alt", "");
                String details = ComponentSupport.mapStr(m, "details", "");
                String effectiveAlt = AccessibilitySupport.firstNonBlank(alt, details, "Gallery image " + (idx + 1));

                if (idx == pool.size()) pool.add(new GalleryTile(ctx));
                GalleryTile slot = pool.get(idx);
                slot.ctx = ctx;
                if (slot.preview != null) {
                    BoundedDialog.applyTheme(slot.preview, ctx);
                    updateImageFrame(slot.previewFrame, src, effectiveAlt, 560, 380, ctx);
                }
                slot.src = src;
                slot.title = effectiveAlt;
                slot.details = details;
                AccessibilitySupport.AccessibleVBox tile = slot.tile;
                AccessibilitySupport.setAccessibleText(tile, effectiveAlt);
                AccessibilitySupport.setAccessibleHelp(tile, details.isEmpty() ? "Open image preview" : details);
                updateImageFrame(slot.frame, src, effectiveAlt, 240, 140, ctx);
                List<Node> kids = new ArrayList<>(3);
                kids.add(slot.frame);
                if (!alt.isEmpty()) {
                    if (!alt.equals(slot.altLabel.getText())) slot.altLabel.setText(alt);
                    kids.add(slot.altLabel);
                }
                if (!details.isEmpty()) {
                    if (!details.equals(slot.detailsLabel.getText())) slot.detailsLabel.setText(details);
                    kids.add(slot.detailsLabel);
                }
                ComponentSupport.reconcileNodes(tile.getChildren(), kids);
                tiles.add(tile);
            }
            ComponentSupport.reconcileNodes(grid.getChildren(), tiles);
            return true;
        }

        /** One gallery tile, kept across frames; its handlers read the latest image. */
        private static final class GalleryTile {
            final AccessibilitySupport.AccessibleVBox tile = new AccessibilitySupport.AccessibleVBox(6);
            final StackPane frame = new StackPane();
            final Label altLabel = new Label();
            final Label detailsLabel = new Label();
            RenderContext ctx;
            String src = "";
            String title = "";
            String details = "";
            StackPane preview;
            StackPane previewFrame;

            GalleryTile(RenderContext ctx) {
                this.ctx = ctx;
                tile.setMaxWidth(Double.MAX_VALUE);
                tile.setFocusTraversable(true);
                tile.setAccessibleRole(AccessibleRole.BUTTON);
                frame.getStyleClass().add("openui-image-frame");
                frame.setAlignment(Pos.CENTER);
                frame.setMaxWidth(Double.MAX_VALUE);
                altLabel.getStyleClass().add("openui-list-title");
                altLabel.setWrapText(true);
                detailsLabel.getStyleClass().add("openui-image-caption");
                detailsLabel.setWrapText(true);
                Runnable openPreview = () -> openGalleryPreview(this);
                tile.setOnMouseClicked(e -> openPreview.run());
                tile.setOnFire(openPreview);
            }
        }

        private static void openGalleryPreview(GalleryTile slot) {
            if (slot.preview != null) return;
            Node owner = slot.tile;
            String src = slot.src;
            String title = slot.title;
            String details = slot.details;
            RenderContext ctx = slot.ctx;
            javafx.scene.Scene ownerScene = owner.getScene();
            if (ownerScene == null || ownerScene.getWindow() == null) return;
            javafx.stage.Stage stage = new javafx.stage.Stage();
            stage.initOwner(ownerScene.getWindow());
            stage.initModality(javafx.stage.Modality.WINDOW_MODAL);
            stage.setTitle(title);

            VBox sheet = new VBox(10);
            sheet.getStyleClass().add("openui-modal-sheet");
            sheet.setPrefWidth(600);

            Label headerLbl = new Label(title);
            headerLbl.getStyleClass().add("openui-modal-title");
            HBox.setHgrow(headerLbl, Priority.ALWAYS);
            Button closeBtn = new Button();
            closeBtn.getStyleClass().addAll("openui-btn", "openui-btn-tertiary", "openui-icon-btn");
            Node closeIcon = IconGlyphs.createIcon("x", null, 16);
            AccessibilitySupport.markDecorative(closeIcon);
            closeBtn.setGraphic(closeIcon);
            closeBtn.setAccessibleText("Close preview");
            closeBtn.setOnAction(e -> stage.close());
            HBox header = new HBox(8, headerLbl, closeBtn);
            header.setAlignment(Pos.CENTER_LEFT);

            slot.previewFrame = buildImageFrame(src, title, 560, 380, ctx);
            VBox body = new VBox(10, slot.previewFrame);
            if (!details.isEmpty()) {
                Label d = new Label(details);
                d.getStyleClass().add("openui-image-caption");
                d.setWrapText(true);
                body.getChildren().add(d);
            }
            sheet.getChildren().addAll(header, BoundedDialog.scroller(body));
            StackPane wrapper = new StackPane(sheet);
            wrapper.getStyleClass().addAll("openui-fx", "openui-root");
            BoundedDialog.applyTheme(wrapper, ctx);
            slot.preview = wrapper;
            wrapper.setPadding(new Insets(16));
            javafx.scene.Scene modalScene = new javafx.scene.Scene(wrapper);
            modalScene.getStylesheets().addAll(ComponentSupport.collectStylesheets(owner));
            modalScene.setOnKeyPressed(ke -> {
                if (ke.getCode() == javafx.scene.input.KeyCode.ESCAPE) stage.close();
            });
            javafx.beans.value.ChangeListener<javafx.scene.Scene> detachListener = (obs, oldS, newS) -> {
                if (newS == null && stage.isShowing()) stage.close();
            };
            owner.sceneProperty().addListener(detachListener);
            stage.setOnHidden(e -> {
                owner.sceneProperty().removeListener(detachListener);
                slot.preview = null;
                slot.previewFrame = null;
            });
            stage.setScene(modalScene);
            stage.show();
            BoundedDialog.fit(stage, true);
        }
    }

    // ── 20. CodeBlock ────────────────────────────────────────────────────────

    public static final class CodeBlockComponent implements FxComponent {
        private static void highlight(TextFlow body, String language, String code) {
            var children = body.getChildren();
            var tokens = CodeTokenizer.tokenize(language, code);
            List<Text> appended = new ArrayList<>();
            // Keep existing runs attached, including an unfinished token growing at the end.
            for (int i = 0; i < tokens.size(); i++) {
                var token = tokens.get(i);
                String style = "openui-code-" + token.kind();
                if (i >= children.size()) {
                    Text text = new Text(token.text());
                    text.getStyleClass().add(style);
                    appended.add(text);
                } else {
                    Text text = (Text) children.get(i);
                    if (!text.getText().equals(token.text())) text.setText(token.text());
                    if (!text.getStyleClass().contains(style)) text.getStyleClass().setAll(style);
                }
            }
            if (!appended.isEmpty()) children.addAll(appended);
            if (children.size() > tokens.size()) children.remove(tokens.size(), children.size());
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(0);
            box.getStyleClass().add("openui-codeblock");

            Label langLbl = new Label();
            langLbl.getStyleClass().add("openui-codeblock-lang");
            Region spacer = new Region();
            AccessibilitySupport.markDecorative(spacer);
            HBox.setHgrow(spacer, Priority.ALWAYS);

            TextFlow body = new TextFlow();
            body.getStyleClass().add("openui-codeblock-text");
            body.setMinHeight(Region.USE_PREF_SIZE);
            body.setMaxWidth(Double.MAX_VALUE);

            Button copyBtn = new Button("Copy");
            copyBtn.getStyleClass().add("openui-codeblock-copy");
            copyBtn.setAccessibleText("Copy code");
            copyBtn.setOnAction(e -> {
                try {
                    ClipboardContent cc = new ClipboardContent();
                    cc.putString(body.getAccessibleText());
                    Clipboard.getSystemClipboard().setContent(cc);
                    copyBtn.setText("Copied!");
                    PauseTransition pt = new PauseTransition(Duration.seconds(1.5));
                    pt.setOnFinished(ev -> copyBtn.setText("Copy"));
                    pt.play();
                } catch (Exception ignored) {
                    // headless environment without clipboard
                }
            });

            HBox header = new HBox(8, langLbl, spacer, copyBtn);
            header.getStyleClass().add("openui-codeblock-header");
            header.setAlignment(Pos.CENTER_LEFT);

            box.getChildren().addAll(header, body);
            box.getProperties().put("openui.code.lang", langLbl);
            box.getProperties().put("openui.code.body", body);
            box.getProperties().put("openui.code.copy", copyBtn);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Label langLbl = (Label) box.getProperties().get("openui.code.lang");
            TextFlow body = (TextFlow) box.getProperties().get("openui.code.body");
            Button copyBtn = (Button) box.getProperties().get("openui.code.copy");
            if (langLbl == null || body == null) return false;
            String lang = ComponentSupport.str(node.props(), "language", "text");
            String code = ComponentSupport.str(node.props(), "codeString", "");
            boolean languageChanged = !lang.equals(langLbl.getText());
            ComponentSupport.setText(langLbl, lang);
            AccessibilitySupport.setAccessibleText(langLbl, lang);
            if (languageChanged || !code.equals(body.getAccessibleText())) {
                highlight(body, lang, code);
                body.setAccessibleText(code);
            }
            body.setAccessibleRole(AccessibleRole.TEXT);
            body.setAccessibleRoleDescription(lang + " code block");
            if (copyBtn != null) {
                AccessibilitySupport.setAccessibleText(copyBtn, "Copy " + lang + " code");
            }
            return true;
        }
    }

    // ── 21. InlineHeader ─────────────────────────────────────────────────────

    public static final class InlineHeaderComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(2);
            box.getStyleClass().add("openui-inline-header");
            Label heading = new Label();
            heading.getStyleClass().add("openui-inline-header-heading");
            heading.setWrapText(true);
            Label desc = new Label();
            desc.getStyleClass().add("openui-inline-header-desc");
            desc.setWrapText(true);
            box.getChildren().addAll(heading, desc);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box) || box.getChildren().size() < 2) return false;
            Label heading = (Label) box.getChildren().get(0);
            Label desc = (Label) box.getChildren().get(1);
            String h = ComponentSupport.str(node.props(), "heading", "");
            String d = ComponentSupport.str(node.props(), "description", "");
            if (Objects.equals(box.getProperties().get("openui.ih.h"), h)
                    && Objects.equals(box.getProperties().get("openui.ih.d"), d)) {
                return true;
            }
            box.getProperties().put("openui.ih.h", h);
            box.getProperties().put("openui.ih.d", d);
            if (!Objects.equals(heading.getText(), h)) heading.setText(h);
            AccessibilitySupport.markHeading(heading, h, 0);
            if (!Objects.equals(desc.getText(), d)) desc.setText(d);
            boolean hasD = !d.isEmpty();
            if (desc.isManaged() != hasD) desc.setManaged(hasD);
            if (desc.isVisible() != hasD) desc.setVisible(hasD);
            desc.setAccessibleRole(AccessibleRole.TEXT);
            AccessibilitySupport.setAccessibleText(desc, d);
            return true;
        }
    }
}
