package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.skin.TextFieldSkin;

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
        private boolean attached;

        TextState(TextInputControl control) {
            control.textProperty().addListener((obs, old, text) -> {
                if (syncing) return;
                // An action can reset this edit before the next render pulse.
                storeText = text;
                edit(text);
            });
            // react-ui clears the message on focus and checks the rules on blur.
            control.focusedProperty().addListener((obs, was, focused) -> {
                if (focused) clearError();
                else validate();
            });
        }

        void sync(TextInputControl control, UINode node, RenderContext ctx) {
            Object value = updateField(node.props(), ctx);
            String text = Objects.toString(value, "");
            if (control.isFocused() && text.equals(storeText)) return;
            storeText = text;
            syncing = true;
            try {
                ComponentSupport.patchTextInput(control, text);
                if (!attached) {
                    ctx.trackSelection(control, fieldName);
                    attached = true;
                }
            } finally {
                syncing = false;
            }
        }
    }

    /** Node property holding an Input's type hint, kept when a FormControl sets the help text. */
    public static final String TYPE_HINT = "openui.input.typeHint";

    public static final class InputComponent implements FxComponent {
        // A nonempty password prefix remains sensitive even if finish implicitly closes it.
        private static String inputType(UINode node, RenderContext ctx) {
            String raw = node.props().string("type");
            if (raw == null) return "text";
            String type = raw.toLowerCase(Locale.ROOT);
            if (type.isEmpty() && !node.props().isOpenInput()) return "text";
            if ("password".startsWith(type) && !type.equals("password")
                    && !ctx.isProvisional(raw) && !ctx.isTruncated(raw)) return "text";
            return type;
        }

        private static boolean password(String type) {
            return type.length() >= 2 && "password".startsWith(type);
        }

        // The type can be missing or still ambiguous ("p" may become "phone"). Use
        // PasswordField's clipboard and accessibility behavior while the skin masks edits.
        private static final class StreamingField extends TextField {
            @Override public void cut() {
                if (!(getSkin() instanceof PrefixSkin)) super.cut();
            }

            @Override public void copy() {
                if (!(getSkin() instanceof PrefixSkin)) super.copy();
            }

            @Override public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
                if (attribute == AccessibleAttribute.TEXT && getSkin() instanceof PrefixSkin) return null;
                return super.queryAccessibleAttribute(attribute, parameters);
            }
        }

        private static final class PrefixSkin extends TextFieldSkin {
            PrefixSkin(TextField field) { super(field); }

            @Override protected String maskText(String text) {
                return "•".repeat(text.length());
            }
        }

        private static void maskPrefix(TextField field, boolean mask) {
            if (mask == (field.getSkin() instanceof PrefixSkin)) return;
            int anchor = field.getAnchor();
            int caret = field.getCaretPosition();
            // Replace the skin in one step. The old skin removes its own children when disposed, and a
            // null skin in between makes CSS read skin properties from no skin once styles were applied.
            field.setSkin(mask ? new PrefixSkin(field) : new TextFieldSkin(field));
            field.selectRange(anchor, caret);
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            return createField(node, ctx, null);
        }

        private TextField createField(UINode node, RenderContext ctx, TextField previous) {
            String type = inputType(node, ctx);
            TextField tf = password(type) ? new PasswordField() : new StreamingField();
            tf.getStyleClass().add("openui-input");
            tf.setMaxWidth(Double.MAX_VALUE);

            if (previous != null) tf.setText(previous.getText());
            TextState state = new TextState(tf);
            tf.getProperties().put("openui.input.state", state);

            update(tf, node, ctx);
            return tf;
        }

        @Override
        public Node recreate(Node previous, UINode node, RenderContext ctx) {
            if (!(previous instanceof TextField old)) return create(node, ctx);
            TextState before = (TextState) old.getProperties().get("openui.input.state");
            if (before == null || !before.acceptsName(ComponentSupport.str(node.props(), "name", ""))) {
                return create(node, ctx);
            }
            TextField next = createField(node, ctx, old);
            int anchor = old.getAnchor();
            int caret = old.getCaretPosition();
            next.selectRange(anchor, caret);
            var scene = old.getScene();
            if (scene != null && scene.getFocusOwner() == old) {
                // Focus synchronously on attachment. A later pulse may otherwise traverse to
                // the first field, and a queued request could outlive another replacement.
                next.sceneProperty().addListener(new ChangeListener<Scene>() {
                    @Override
                    public void changed(ObservableValue<? extends Scene> obs, Scene from, Scene to) {
                        obs.removeListener(this);
                        if (to == scene) {
                            next.requestFocus();
                            next.selectRange(anchor, caret);
                        }
                    }
                });
            }
            return next;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof TextField tf)) return false;
            String type = inputType(node, ctx);
            if ((tf instanceof PasswordField) != password(type)) return false;

            TextState state = (TextState) tf.getProperties().get("openui.input.state");
            if (state == null) return false;

            // A type argument that has started and may still become "password" masks the field. Before
            // the type argument appears, any open Input could still become a password field, so it
            // takes typing but masks it, and a restored value too. The mask is in place before the
            // first keystroke, so typed text never shows in plain. Once the type is known to be
            // something else, the text shows; a password type swaps in a PasswordField that keeps it.
            boolean untyped = ctx.isStreaming() && node.props().isOpenInput() && !node.props().has("type");
            state.sync(tf, node, ctx);
            maskPrefix(tf, type.equals("p") || type.isEmpty() || untyped);

            ComponentSupport.setStyleFlag(tf, "openui-inline-number", "number".equals(type));
            ComponentSupport.setStyleFlag(tf, "openui-input-url", "url".equals(type));

            String placeholder = ComponentSupport.str(node.props(), "placeholder", "");
            if (!Objects.equals(tf.getPromptText(), placeholder)) {
                tf.setPromptText(placeholder);
            }

            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            ComponentSupport.setStyleFlag(tf, "openui-input-error", err != null && !err.isBlank());
            String formLabel = AccessibilitySupport.formLabel(tf);
            AccessibilitySupport.setAccessibleText(tf, AccessibilitySupport.firstNonBlank(formLabel, placeholder,
                    AccessibilitySupport.humanizeName(state.fieldName), "Text input"));
            String typeHint = switch (type) {
                case "email" -> "Email address";
                case "number" -> "Numeric value";
                case "url" -> "URL";
                case "password" -> "Password";
                default -> null;
            };
            tf.getProperties().put(TYPE_HINT, typeHint);
            if (formLabel == null) AccessibilitySupport.setAccessibleHelp(tf, AccessibilitySupport.combineHelp(typeHint, err));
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
            ta.setPrefRowCount(Math.max(1, rows));

            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            ComponentSupport.setStyleFlag(ta, "openui-input-error", err != null && !err.isBlank());
            String formLabel = AccessibilitySupport.formLabel(ta);
            AccessibilitySupport.setAccessibleText(ta, AccessibilitySupport.firstNonBlank(formLabel, placeholder,
                    AccessibilitySupport.humanizeName(state.fieldName), "Text area"));
            if (formLabel == null) AccessibilitySupport.setAccessibleHelp(ta, AccessibilitySupport.combineHelp(null, err));
            ComponentSupport.applyStreamingState(ta, ctx);
            return true;
        }
    }
}
