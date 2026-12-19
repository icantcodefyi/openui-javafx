package dev.openuifx.components.content;

import dev.openuifx.api.Binding;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.support.PlotterMotion;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.Objects;

/**
 * Renders {@code Callout}: a title and Markdown description in a box styled by its variant,
 * which can dismiss itself after a delay.
 */
final class CalloutRenderer implements FxComponent {

    private static final class CalloutState {
        PauseTransition dismissTimer;
        Binding binding;

        void stop() {
            if (dismissTimer != null) dismissTimer.stop();
            dismissTimer = null;
            binding = null;
        }
    }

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
