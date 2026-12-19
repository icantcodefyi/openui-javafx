package dev.openuifx.components.content;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.BoundedDialog;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.ResponsiveGridPane;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Renders {@code ImageGallery}: a grid of thumbnails, each of which opens a larger preview.
 */
final class ImageGalleryRenderer implements FxComponent {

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
                ImageFrames.updateImageFrame(slot.previewFrame, src, effectiveAlt, 560, 380, ctx);
            }
            slot.src = src;
            slot.title = effectiveAlt;
            slot.details = details;
            AccessibilitySupport.AccessibleVBox tile = slot.tile;
            AccessibilitySupport.setAccessibleText(tile, effectiveAlt);
            AccessibilitySupport.setAccessibleHelp(tile, details.isEmpty() ? "Open image preview" : details);
            ImageFrames.updateImageFrame(slot.frame, src, effectiveAlt, 240, 140, ctx);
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
        final StackPane frame = ImageFrames.emptyImageFrame();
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
        Scene ownerScene = owner.getScene();
        if (ownerScene == null || ownerScene.getWindow() == null) return;
        Stage stage = new Stage();
        stage.initOwner(ownerScene.getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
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

        slot.previewFrame = ImageFrames.buildImageFrame(src, title, 560, 380, ctx);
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
        Scene modalScene = new Scene(wrapper);
        modalScene.getStylesheets().addAll(ComponentSupport.collectStylesheets(owner));
        modalScene.setOnKeyPressed(ke -> {
            if (ke.getCode() == KeyCode.ESCAPE) stage.close();
        });
        ChangeListener<Scene> detachListener = (obs, oldS, newS) -> {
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
