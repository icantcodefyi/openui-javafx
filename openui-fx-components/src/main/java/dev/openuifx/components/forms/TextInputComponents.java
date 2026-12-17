package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Node;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;

import java.util.Locale;
import java.util.Objects;

/**
 * Text input form controls: Input and TextArea.
 */
public final class TextInputComponents {

    private TextInputComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Input", new InputComponent());
        registry.register("TextArea", new TextAreaComponent());
    }

    private static final class TextState extends FieldState {
        private String storeText;

        TextState(TextInputControl control) {
            control.textProperty().addListener((obs, old, text) -> {
                if (syncing) return;
                // An action can reset this edit before the next render pulse.
                storeText = text;
                edit(text);
            });
        }

        void sync(TextInputControl control, UINode node, RenderContext ctx) {
            Object value = updateField(node.props(), ctx);
            if (value == null && node.props().binding("value") == null) return;
            String text = Objects.toString(value, "");
            if (control.isFocused() && text.equals(storeText)) return;
            storeText = text;
            syncing = true;
            try {
                ComponentSupport.patchTextInput(control, text);
            } finally {
                syncing = false;
            }
        }
    }

    public static final class InputComponent implements FxComponent {
        private static boolean password(String type, RenderContext ctx) {
            // No other Input type starts with "p". Mask from the first streamed prefix.
            return "password".equals(type) || (ctx.isStreaming() && !type.isEmpty() && "password".startsWith(type));
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            String type = ComponentSupport.str(node.props(), "type", "text").toLowerCase(Locale.ROOT);
            TextField tf = password(type, ctx) ? new PasswordField() : new TextField();
            tf.getStyleClass().add("openui-input");
            tf.setMaxWidth(Double.MAX_VALUE);

            TextState state = new TextState(tf);
            tf.getProperties().put("openui.input.state", state);

            update(tf, node, ctx);
            return tf;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof TextField tf)) return false;
            String type = ComponentSupport.str(node.props(), "type", "text").toLowerCase(Locale.ROOT);
            if ((tf instanceof PasswordField) != password(type, ctx)) return false;

            TextState state = (TextState) tf.getProperties().get("openui.input.state");
            if (state == null) return false;

            state.sync(tf, node, ctx);

            ComponentSupport.setStyleFlag(tf, "openui-inline-number", "number".equals(type));
            ComponentSupport.setStyleFlag(tf, "openui-input-url", "url".equals(type));

            String placeholder = ComponentSupport.str(node.props(), "placeholder", "");
            if (!Objects.equals(tf.getPromptText(), placeholder)) {
                tf.setPromptText(placeholder);
            }

            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            ComponentSupport.setStyleFlag(tf, "openui-input-error", err != null && !err.isBlank());
            AccessibilitySupport.setAccessibleText(tf,
                    AccessibilitySupport.firstNonBlank(placeholder, AccessibilitySupport.humanizeName(state.fieldName), "Text input"));
            String typeHint = switch (type) {
                case "email" -> "Email address";
                case "number" -> "Numeric value";
                case "url" -> "URL";
                case "password" -> "Password";
                default -> null;
            };
            AccessibilitySupport.setAccessibleHelp(tf, AccessibilitySupport.combineHelp(typeHint, err));
            ComponentSupport.applyStreamingState(tf, ctx);
            return true;
        }
    }

    public static final class TextAreaComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            TextArea ta = new TextArea();
            ta.getStyleClass().add("openui-textarea");
            ta.setWrapText(true);
            ta.setMaxWidth(Double.MAX_VALUE);

            TextState state = new TextState(ta);
            ta.getProperties().put("openui.ta.state", state);

            update(ta, node, ctx);
            return ta;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof TextArea ta)) return false;
            TextState state = (TextState) ta.getProperties().get("openui.ta.state");
            if (state == null) return false;

            state.sync(ta, node, ctx);

            String placeholder = ComponentSupport.str(node.props(), "placeholder", "");
            if (!Objects.equals(ta.getPromptText(), placeholder)) ta.setPromptText(placeholder);

            int rows = (int) ComponentSupport.num(node.props(), "rows", 4);
            ta.setPrefRowCount(Math.max(2, rows));

            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            ComponentSupport.setStyleFlag(ta, "openui-input-error", err != null && !err.isBlank());
            AccessibilitySupport.setAccessibleText(ta,
                    AccessibilitySupport.firstNonBlank(placeholder, AccessibilitySupport.humanizeName(state.fieldName), "Text area"));
            AccessibilitySupport.setAccessibleHelp(ta, AccessibilitySupport.combineHelp(null, err));
            ComponentSupport.applyStreamingState(ta, ctx);
            return true;
        }
    }
}
