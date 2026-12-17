package dev.openuifx.components.forms;

import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Node;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;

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

    private static final class TextInputState {
        boolean syncing;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName = "";
    }

    public static final class InputComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            String type = ComponentSupport.str(node.props(), "type", "text").toLowerCase(Locale.ROOT);
            TextField tf = "password".equals(type) ? new PasswordField() : new TextField();
            tf.getStyleClass().add("openui-input");
            tf.setMaxWidth(Double.MAX_VALUE);

            TextInputState state = new TextInputState();
            tf.getProperties().put("openui.input.type", type);
            tf.getProperties().put("openui.input.state", state);

            tf.textProperty().addListener((obs, oldVal, newVal) -> {
                if (state.syncing || state.lastCtx == null) return;
                ComponentSupport.writeFieldValue(state.lastProps, state.fieldName, newVal, state.lastCtx);
            });

            update(tf, node, ctx);
            return tf;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof TextField tf)) return false;
            String type = ComponentSupport.str(node.props(), "type", "text").toLowerCase(Locale.ROOT);
            boolean prevPw = "password".equals(tf.getProperties().get("openui.input.type"));
            if (prevPw != "password".equals(type)) return false;
            tf.getProperties().put("openui.input.type", type);

            TextInputState state = (TextInputState) tf.getProperties().get("openui.input.state");
            if (state == null) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            ComponentSupport.setStyleFlag(tf, "openui-inline-number", "number".equals(type));
            ComponentSupport.setStyleFlag(tf, "openui-input-url", "url".equals(type));

            String placeholder = ComponentSupport.str(node.props(), "placeholder", "");
            if (!Objects.equals(tf.getPromptText(), placeholder)) {
                tf.setPromptText(placeholder);
            }

            Binding binding = node.props().binding("value");
            Object val = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            if (val != null || binding != null) {
                state.syncing = true;
                try {
                    ComponentSupport.patchTextInput(tf, val == null ? "" : String.valueOf(val));
                } finally {
                    state.syncing = false;
                }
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

            TextInputState state = new TextInputState();
            ta.getProperties().put("openui.ta.state", state);

            ta.textProperty().addListener((obs, oldVal, newVal) -> {
                if (state.syncing || state.lastCtx == null) return;
                ComponentSupport.writeFieldValue(state.lastProps, state.fieldName, newVal, state.lastCtx);
            });

            update(ta, node, ctx);
            return ta;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof TextArea ta)) return false;
            TextInputState state = (TextInputState) ta.getProperties().get("openui.ta.state");
            if (state == null) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            String placeholder = ComponentSupport.str(node.props(), "placeholder", "");
            if (!Objects.equals(ta.getPromptText(), placeholder)) ta.setPromptText(placeholder);

            int rows = (int) ComponentSupport.num(node.props(), "rows", 4);
            ta.setPrefRowCount(Math.max(2, rows));

            Binding binding = node.props().binding("value");
            Object val = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            if (val != null || binding != null) {
                state.syncing = true;
                try {
                    ComponentSupport.patchTextInput(ta, val == null ? "" : String.valueOf(val));
                } finally {
                    state.syncing = false;
                }
            }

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
