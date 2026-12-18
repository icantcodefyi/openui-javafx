package dev.openuifx.components.layout;

import dev.openuifx.api.Binding;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.BoundedDialog;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;

/** Modal: a dialog in its own stage, shown while its {@code open} prop or binding is true. */
public final class ModalComponent implements FxComponent {
    private static final class ModalState {
        Stage dialogStage;
        StackPane dialogWrapper;
        final VBox sheet = new VBox(14);
        final Label titleLbl = new Label();
        final VBox contentBox = new VBox(12);
        final ScrollPane scroller = BoundedDialog.scroller(contentBox);
        Binding openBinding;
        RenderContext lastCtx;
        String lastTitle = "";
        boolean showing;
        boolean dismissedLiteral;
        ChangeListener<Window> windowListener;
    }

    @Override
    public Node create(UINode node, RenderContext ctx) {
        StackPane anchor = new StackPane();
        anchor.getStyleClass().add("openui-modal-anchor");
        anchor.setManaged(false);
        anchor.setVisible(false);

        ModalState state = new ModalState();
        state.sheet.getStyleClass().add("openui-modal-sheet");
        state.sheet.setAccessibleRole(AccessibleRole.DIALOG);
        state.titleLbl.getStyleClass().add("openui-modal-title");
        HBox.setHgrow(state.titleLbl, Priority.ALWAYS);

        Button closeBtn = new Button();
        closeBtn.getStyleClass().addAll("openui-btn", "openui-btn-tertiary", "openui-icon-btn");
        Node closeIcon = IconGlyphs.createIcon("x", null, 16);
        AccessibilitySupport.markDecorative(closeIcon);
        closeBtn.setGraphic(closeIcon);
        closeBtn.setAccessibleText("Close dialog");
        closeBtn.setOnAction(e -> closeModal(anchor, state));

        HBox header = new HBox(8, state.titleLbl, closeBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        Separator sep = new Separator();
        AccessibilitySupport.markDecorative(sep);
        state.sheet.getChildren().addAll(header, sep, state.scroller);
        // Content can also grow between renders, e.g. a tab switch or a loaded image.
        state.contentBox.layoutBoundsProperty().addListener((obs, old, bounds) -> {
            if (state.dialogStage != null && bounds.getHeight() > old.getHeight()) {
                BoundedDialog.fit(state.dialogStage, false);
            }
        });

        state.windowListener = (obs, oldWin, newWin) -> onWindowChanged(anchor, state, newWin);
        anchor.sceneProperty().addListener((obs, oldScene, newScene) -> onSceneChanged(anchor, state, oldScene, newScene));

        anchor.getProperties().put("openui.modal.state", state);
        update(anchor, node, ctx);
        return anchor;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof StackPane anchor)) return false;
        if (!(anchor.getProperties().get("openui.modal.state") instanceof ModalState state)) return false;

        state.lastCtx = ctx;
        state.openBinding = node.props().binding("open");
        String title = ComponentSupport.str(node.props(), "title", "");
        state.lastTitle = title;
        state.titleLbl.setText(title);
        AccessibilitySupport.markHeading(state.titleLbl, title, 0);
        AccessibilitySupport.setAccessibleText(state.sheet, AccessibilitySupport.firstNonBlank(title, "Dialog"));

        String size = ComponentSupport.str(node.props(), "size", "md");
        double prefWidth = switch (size.toLowerCase()) {
            case "sm" -> 380;
            case "lg" -> 700;
            default -> 520;
        };
        state.sheet.setPrefWidth(prefWidth);

        Object openVal = state.openBinding != null ? ctx.read(state.openBinding) : node.props().raw("open");
        boolean shouldOpen = ComponentSupport.isTruthy(openVal);

        if (!shouldOpen || state.openBinding != null) state.dismissedLiteral = false;
        boolean open = shouldOpen && !state.dismissedLiteral;

        // A Radix dialog mounts its content only while open, so a closed modal's fields neither
        // register in the enclosing form nor block its submit. Their values stay in form state.
        if (open) {
            ComponentSupport.reconcileChildren(
                    state.contentBox.getChildren(),
                    ComponentSupport.uiContent(node.props(), "children"),
                    ctx
            );
        } else if (!state.contentBox.getChildren().isEmpty()) {
            state.contentBox.getChildren().clear();
        }

        syncModalThemeAndStyles(anchor, state, ctx);

        if (open) {
            if (state.dialogStage != null && state.dialogStage.getModality() != modality(ctx)) {
                replaceStage(anchor, state, ctx);
            }
            if (!state.showing || (hasWindow(anchor) && (state.dialogStage == null || !state.dialogStage.isShowing()))) {
                openModal(anchor, state, title, ctx);
            } else if (state.dialogStage != null) {
                state.dialogStage.setTitle(title);
                BoundedDialog.fit(state.dialogStage, false);
            }
        } else if (state.showing
                || (state.dialogStage != null && state.dialogStage.isShowing())
                || !anchor.getChildren().isEmpty()) {
            hideModal(anchor, state);
        }
        return true;
    }

    private static boolean hasWindow(StackPane anchor) {
        Scene scene = anchor.getScene();
        return scene != null && scene.getWindow() != null;
    }

    private void onSceneChanged(StackPane anchor, ModalState state, Scene oldScene, Scene newScene) {
        if (oldScene != null) {
            oldScene.windowProperty().removeListener(state.windowListener);
        }
        if (newScene == null) {
            disposeDialogStage(state);
            return;
        }
        newScene.windowProperty().addListener(state.windowListener);
        onWindowChanged(anchor, state, newScene.getWindow());
    }

    private void onWindowChanged(StackPane anchor, ModalState state, Window newWindow) {
        if (newWindow == null) {
            disposeDialogStage(state);
            return;
        }
        if (state.showing) {
            openModal(anchor, state, state.lastTitle, state.lastCtx);
        }
    }

    private void syncModalThemeAndStyles(StackPane anchor, ModalState state, RenderContext ctx) {
        if (state.dialogWrapper != null) {
            BoundedDialog.applyTheme(state.dialogWrapper, ctx);
        }
        if (state.dialogStage != null && state.dialogStage.getScene() != null && anchor.getScene() != null) {
            List<String> sheets = ComponentSupport.collectStylesheets(anchor);
            var modalSheets = state.dialogStage.getScene().getStylesheets();
            if (!modalSheets.equals(sheets)) {
                modalSheets.setAll(sheets);
            }
        }
    }

    private static Modality modality(RenderContext ctx) {
        return ctx.isStreaming() ? Modality.NONE : Modality.WINDOW_MODAL;
    }

    private Stage createStage(StackPane anchor, ModalState state, Window owner, RenderContext ctx) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(modality(ctx));
        stage.setOnCloseRequest(e -> closeModal(anchor, state));
        return stage;
    }

    // Modality is immutable after first show. Transfer the whole scene so skins,
    // listeners and user edits survive both stream completion and later reopens.
    private void replaceStage(StackPane anchor, ModalState state, RenderContext ctx) {
        Stage old = state.dialogStage;
        Scene scene = old.getScene();
        Node focus = scene.getFocusOwner();
        TextInputControl input = focus instanceof TextInputControl field ? field : null;
        int start = input == null ? 0 : input.getAnchor();
        int end = input == null ? 0 : input.getCaretPosition();
        double scroll = state.scroller.getVvalue();
        boolean showing = old.isShowing();
        Stage next = createStage(anchor, state, old.getOwner(), ctx);
        next.setTitle(state.lastTitle);
        next.setX(old.getX());
        next.setY(old.getY());
        next.setWidth(old.getWidth());
        next.setHeight(old.getHeight());
        // The focus owner loses focus while the scene has no window. The user has not left it, so
        // controls that commit on blur, such as a DatePicker with a value waiting, must not commit.
        scene.getProperties().put(ComponentSupport.MOVING_SCENE, Boolean.TRUE);
        try {
            old.hide();
            old.setScene(null);
            state.dialogStage = next;
            next.setScene(scene);
            if (showing) {
                next.show();
                if (focus != null) focus.requestFocus();
                if (input != null) input.selectRange(start, end);
                state.scroller.setVvalue(scroll);
            }
        } finally {
            scene.getProperties().remove(ComponentSupport.MOVING_SCENE);
        }
    }

    private void openModal(StackPane anchor, ModalState state, String title, RenderContext ctx) {
        state.showing = true;
        state.lastTitle = title;
        Scene ownerScene = anchor.getScene();
        Window ownerWindow = ownerScene != null ? ownerScene.getWindow() : null;
        if (ownerScene == null || ownerWindow == null) {
            // Truly headless / not yet attached to a window: render inline inside anchor until a window appears
            if (state.dialogStage != null && state.dialogStage.isShowing()) {
                state.dialogStage.hide();
            }
            if (state.dialogWrapper != null) {
                state.dialogWrapper.getChildren().remove(state.sheet);
            }
            if (!anchor.getChildren().contains(state.sheet)) {
                anchor.getChildren().setAll(state.sheet);
            }
            anchor.setManaged(true);
            anchor.setVisible(true);
            return;
        }
        anchor.setManaged(false);
        anchor.setVisible(false);
        anchor.getChildren().clear();

        if (state.dialogStage != null && state.dialogStage.getOwner() != ownerWindow) {
            disposeDialogStage(state);
        }
        if (state.dialogStage == null) {
            Stage stage = createStage(anchor, state, ownerWindow, ctx);
            StackPane wrapper = new StackPane(state.sheet);
            wrapper.getStyleClass().addAll("openui-fx", "openui-root");
            wrapper.setPadding(new Insets(16));

            Scene modalScene = new Scene(wrapper);
            modalScene.setOnKeyPressed(ke -> {
                if (ke.getCode() == KeyCode.ESCAPE) {
                    closeModal(anchor, state);
                }
            });
            stage.setScene(modalScene);
            BoundedDialog.revealFocus(modalScene, state.scroller);
            state.dialogStage = stage;
            state.dialogWrapper = wrapper;
        } else if (state.dialogWrapper != null && !state.dialogWrapper.getChildren().contains(state.sheet)) {
            state.dialogWrapper.getChildren().setAll(state.sheet);
        }
        syncModalThemeAndStyles(anchor, state, ctx);
        state.dialogStage.setTitle(title);
        if (!state.dialogStage.isShowing()) {
            state.scroller.setVvalue(0);
            state.dialogStage.show();
            BoundedDialog.fit(state.dialogStage, true);
        }
    }

    private void disposeDialogStage(ModalState state) {
        if (state.dialogStage != null) {
            if (state.dialogStage.isShowing()) {
                state.dialogStage.close();
            }
            state.dialogStage = null;
        }
        if (state.dialogWrapper != null) {
            state.dialogWrapper.getChildren().clear();
            state.dialogWrapper = null;
        }
    }

    private void hideModal(StackPane anchor, ModalState state) {
        state.showing = false;
        if (state.dialogStage != null && state.dialogStage.isShowing()) {
            state.dialogStage.hide();
        }
        if (anchor != null) {
            anchor.getChildren().clear();
            anchor.setManaged(false);
            anchor.setVisible(false);
        }
    }

    private void closeModal(StackPane anchor, ModalState state) {
        state.dismissedLiteral = state.openBinding == null;
        hideModal(anchor, state);
        if (state.lastCtx == null) return;
        // The next frame unmounts the content, as the update for a closed modal does.
        if (state.openBinding != null) state.lastCtx.write(state.openBinding, false);
        else state.lastCtx.requestRender();
    }
}
