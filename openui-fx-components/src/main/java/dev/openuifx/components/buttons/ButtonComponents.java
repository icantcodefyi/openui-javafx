package dev.openuifx.components.buttons;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;

import java.util.Objects;

/**
 * Button components (3): Button, Buttons, IconButton.
 */
public final class ButtonComponents {

    private ButtonComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Button", new ButtonComponent());
        registry.register("Buttons", new ButtonsComponent());
        registry.register("IconButton", new IconButtonComponent());
    }

    // ── 22. Button ───────────────────────────────────────────────────────────

    public static final class ButtonComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            Button btn = new Button();
            btn.getStyleClass().add("openui-btn");
            btn.setWrapText(true);
            btn.setMinHeight(Button.USE_PREF_SIZE);
            btn.setMnemonicParsing(false);
            // FlowPane measures children at preferred width before breaking rows. A
            // streamed direction change can reparent the same button into a VBox.
            btn.parentProperty().addListener((obs, old, parent) -> {
                if (old instanceof FlowPane) {
                    btn.maxWidthProperty().unbind();
                    btn.setMaxWidth(Button.USE_COMPUTED_SIZE);
                }
                if (parent instanceof FlowPane flow) btn.maxWidthProperty().bind(flow.widthProperty());
            });
            update(btn, node, ctx);
            return btn;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Button btn)) return false;

            String label = ComponentSupport.str(node.props(), "label", "");
            if (!Objects.equals(btn.getText(), label)) {
                btn.setText(label);
            }

            String variant = ComponentSupport.str(node.props(), "variant", "primary");
            String type = ComponentSupport.str(node.props(), "type", "normal");
            String size = ComponentSupport.str(node.props(), "size", "medium");

            AccessibilitySupport.setAccessibleText(btn, AccessibilitySupport.firstNonBlank(label, "Button"));
            AccessibilitySupport.setAccessibleHelp(btn, "destructive".equalsIgnoreCase(type) ? "Destructive action" : null);

            ComponentSupport.setVariantClass(btn, "openui-btn-", variant, "primary", "secondary", "tertiary");
            ComponentSupport.setStyleFlag(btn, "openui-btn-destructive", "destructive".equalsIgnoreCase(type));
            ComponentSupport.setVariantClass(btn, "openui-btn-", size, "extra-small", "small", "medium", "large");

            ActionRef action = node.props().action("action");
            btn.setDisable(ctx.isStreaming());
            ComponentSupport.applyStreamingState(btn, ctx);
            btn.setOnAction(e -> {
                if (ctx != null && !ctx.isStreaming()) {
                    ctx.dispatch(action);
                }
            });
            return true;
        }
    }

    // ── 23. Buttons ──────────────────────────────────────────────────────────

    public static final class ButtonsComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            String dir = ComponentSupport.str(node.props(), "direction", "row");
            Pane pane = "column".equalsIgnoreCase(dir) ? new VBox(8) : new FlowPane(8, 8);
            pane.getStyleClass().add("openui-buttons");
            if (pane instanceof FlowPane flow) {
                flow.setMinWidth(0);
                flow.setAlignment(Pos.CENTER_LEFT);
            }
            update(pane, node, ctx);
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Pane pane)) return false;
            String dir = ComponentSupport.str(node.props(), "direction", "row");
            if ((pane instanceof VBox) != "column".equalsIgnoreCase(dir)) {
                return false;
            }
            ComponentSupport.reconcileChildren(
                    pane.getChildren(),
                    ComponentSupport.uiChildren(node.props(), "buttons"),
                    ctx
            );
            ComponentSupport.applyStreamingState(pane, ctx);
            return true;
        }
    }

    // ── 24. IconButton ───────────────────────────────────────────────────────

    public static final class IconButtonComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            Button btn = new Button();
            btn.getStyleClass().addAll("openui-btn", "openui-icon-btn");
            update(btn, node, ctx);
            return btn;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Button btn)) return false;
            String name = ComponentSupport.str(node.props(), "name", "");
            UINode iconNode = ComponentSupport.uiChild(node.props(), "icon");
            String iconName = iconNode != null ? ComponentSupport.str(iconNode.props(), "name", "") : "";
            String accName = AccessibilitySupport.firstNonBlank(name, AccessibilitySupport.humanizeName(iconName), "Icon button");
            AccessibilitySupport.setAccessibleText(btn, accName);
            if (!name.isEmpty()) {
                Tooltip existingTip = btn.getTooltip();
                if (existingTip == null) {
                    btn.setTooltip(new Tooltip(name));
                } else if (!Objects.equals(existingTip.getText(), name)) {
                    existingTip.setText(name);
                }
            } else {
                btn.setTooltip(null);
            }

            String variant = ComponentSupport.str(node.props(), "variant", "secondary");
            String size = ComponentSupport.str(node.props(), "size", "medium");
            String shape = ComponentSupport.str(node.props(), "shape", "square");

            ComponentSupport.setVariantClass(btn, "openui-btn-", variant, "primary", "secondary", "tertiary");
            ComponentSupport.setVariantClass(btn, "openui-btn-", size, "extra-small", "small", "medium", "large");
            ComponentSupport.setStyleFlag(btn, "openui-icon-btn-circle", "circle".equalsIgnoreCase(shape));

            Node graphic;
            if (iconNode != null) {
                graphic = ctx.render(iconNode);
            } else {
                graphic = IconGlyphs.createIcon(name, null, IconGlyphs.sizeTokenToPx(size, 16));
            }
            AccessibilitySupport.markDecorative(graphic);
            btn.setGraphic(graphic);

            ActionRef action = node.props().action("action");
            btn.setDisable(ctx.isStreaming());
            ComponentSupport.applyStreamingState(btn, ctx);
            btn.setOnAction(e -> {
                if (ctx != null && !ctx.isStreaming()) {
                    ctx.dispatch(action);
                }
            });
            return true;
        }
    }
}
