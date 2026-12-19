package dev.openuifx.components.content;

import dev.openuifx.api.RenderContext;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.util.Objects;

/**
 * The frame every image component draws into. It keeps the same size while the image downloads,
 * fails or decodes, and shows a placeholder until the picture is ready.
 */
final class ImageFrames {

    private ImageFrames() {}

    static StackPane emptyImageFrame() {
        StackPane frame = new StackPane();
        frame.getStyleClass().add("openui-image-frame");
        frame.setAlignment(Pos.CENTER);
        return frame;
    }

    static StackPane buildImageFrame(String src, String alt, double prefWidth, double maxHeight, RenderContext ctx) {
        StackPane frame = emptyImageFrame();
        updateImageFrame(frame, src, alt, prefWidth, maxHeight, ctx);
        return frame;
    }

    static void updateImageFrame(StackPane frame, String src, String alt, double prefWidth, double maxHeight, RenderContext ctx) {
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
        Object prevSrc = frame.getProperties().get("openui.img.src");
        Object prevAlt = frame.getProperties().get("openui.img.alt");
        Object prevStreaming = frame.getProperties().get("openui.img.streaming");
        boolean sameSrc = Objects.equals(prevSrc, src) && !frame.getChildren().isEmpty();
        // A URL is requested once its string has settled, mid-stream included, and a URL that settled
        // once stays settled: the same text cannot be cut short later.
        boolean wasSettled = sameSrc && Boolean.TRUE.equals(frame.getProperties().get("openui.img.settled"));
        // An empty URL loads nothing, so it needs no verdict.
        boolean settled = wasSettled || src != null && !src.isBlank() && ctx.isSettled(src);
        boolean shown = Boolean.TRUE.equals(frame.getProperties().get("openui.img.shown"));
        if (sameSrc && Objects.equals(prevAlt, alt) && wasSettled == settled
                && (shown || Objects.equals(prevStreaming, streaming))) {
            return;
        }
        frame.getProperties().put("openui.img.src", src);
        frame.getProperties().put("openui.img.alt", alt);
        frame.getProperties().put("openui.img.streaming", streaming);
        frame.getProperties().put("openui.img.settled", settled);

        // A URL still arriving keeps the placeholder it has, without rebuilding it on every chunk.
        if (!settled && streaming && Boolean.TRUE.equals(prevStreaming) && !frame.getChildren().isEmpty()
                && !shown) {
            return;
        }

        Image img = settled ? ComponentSupport.loadWholeImageAsync(src, ctx) : null;
        frame.getProperties().put("openui.img.shown", img != null);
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
}
