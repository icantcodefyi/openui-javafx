package dev.openuifx.components.support;

import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Shared accessibility helpers for native JavaFX OpenUI components:
 * accessible text/help patching, heading markers, decorative node suppression,
 * and keyboard-accessible custom controls with JavaFX AccessibleRole / AccessibleAttribute support.
 */
public final class AccessibilitySupport {

    private AccessibilitySupport() {}

    /**
     * The node property a FormControl sets on the input it labels, to its label text. The FormControl
     * then names the input and sets its help, so the input's own update leaves both alone instead of
     * setting them to something else for the FormControl to set back.
     */
    public static final String FORM_LABEL = "openui.form.label";

    /** The label a FormControl gives {@code input}, possibly blank, or {@code null} outside a FormControl. */
    public static String formLabel(Node input) {
        return input.hasProperties() && input.getProperties().get(FORM_LABEL) instanceof String label ? label : null;
    }

    /** Returns the first non-null, non-blank candidate (trimmed), or empty string if none match. */
    public static String firstNonBlank(String... candidates) {
        if (candidates == null) return "";
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return "";
    }

    /**
     * Converts kebab-case, snake_case, or camelCase identifiers (e.g. {@code "refresh-cw"},
     * {@code "first_name"}, {@code "emailErr"}) into readable words for screen readers.
     */
    public static String humanizeName(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String cleaned = raw.trim().replace('_', ' ').replace('-', ' ');
        StringBuilder out = new StringBuilder(cleaned.length() + 4);
        for (int i = 0; i < cleaned.length(); i++) {
            char ch = cleaned.charAt(i);
            if (i > 0 && Character.isUpperCase(ch) && Character.isLowerCase(cleaned.charAt(i - 1))) {
                out.append(' ');
            }
            out.append(ch);
        }
        return out.toString().replaceAll("\\s+", " ").trim();
    }

    /** Combines optional hint and validation error into a single accessibleHelp string, or null when empty. */
    public static String combineHelp(String hint, String error) {
        boolean hasErr = error != null && !error.isBlank();
        boolean hasHint = hint != null && !hint.isBlank();
        if (hasErr && hasHint) {
            return "Error: " + error.trim() + ". " + hint.trim();
        }
        if (hasErr) {
            return "Error: " + error.trim();
        }
        if (hasHint) {
            return hint.trim();
        }
        return null;
    }

    /** Updates {@code accessibleText} only when the value actually changed. */
    public static void setAccessibleText(Node node, String text) {
        if (node == null) return;
        String normalized = (text == null || text.isBlank()) ? null : text.trim();
        if (!Objects.equals(node.getAccessibleText(), normalized)) {
            node.setAccessibleText(normalized);
        }
    }

    /** Updates {@code accessibleHelp} only when the value actually changed. */
    public static void setAccessibleHelp(Node node, String help) {
        if (node == null) return;
        String normalized = (help == null || help.isBlank()) ? null : help.trim();
        if (!Objects.equals(node.getAccessibleHelp(), normalized)) {
            node.setAccessibleHelp(normalized);
        }
    }

    /** Marks a node as a heading using {@link AccessibleRole#TEXT} and a JavaFX role description marker. */
    public static void markHeading(Node node, String text, int level) {
        if (node == null) return;
        node.setAccessibleRole(AccessibleRole.TEXT);
        node.setAccessibleRoleDescription(level > 0 ? "heading level " + level : "heading");
        setAccessibleText(node, text);
    }

    /** Marks a purely decorative node (hairline, tick, overlay, spacer, icon inside a labeled button) non-focusable and silent. */
    public static void markDecorative(Node node) {
        if (node == null) return;
        node.setFocusTraversable(false);
        node.setAccessibleText(null);
        node.setAccessibleHelp(null);
        node.setAccessibleRoleDescription(null);
    }

    /** Installs Space and Enter keyboard activation on a custom interactive node. */
    public static void installKeyboardActivation(Node node, Runnable action) {
        if (node == null) return;
        if (action == null) {
            node.setOnKeyPressed(null);
            return;
        }
        node.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.SPACE || e.getCode() == KeyCode.ENTER) {
                action.run();
                e.consume();
            }
        });
    }

    /**
     * Button with {@link AccessibleRole#TAB_ITEM} that reports its selected state to screen readers.
     */
    public static final class AccessibleTabButton extends Button {
        private boolean selected;

        public AccessibleTabButton(String text) {
            super(text);
            setAccessibleRole(AccessibleRole.TAB_ITEM);
        }

        public void setTabSelected(boolean selected) {
            if (this.selected != selected) {
                this.selected = selected;
                notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
            }
        }

        @Override
        public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
            if (attribute == AccessibleAttribute.SELECTED) {
                return selected;
            }
            return super.queryAccessibleAttribute(attribute, parameters);
        }
    }

    /**
     * Custom-drawn toggle switch ({@link StackPane}) exposing {@link AccessibleRole#CHECK_BOX}
     * with role description {@code "switch"}, live {@link AccessibleAttribute#SELECTED} state,
     * and {@link AccessibleAction#FIRE} support.
     */
    public static final class AccessibleToggleSwitch extends StackPane {
        private boolean checked;
        private Runnable onFire;

        public AccessibleToggleSwitch() {
            setAccessibleRole(AccessibleRole.CHECK_BOX);
            setAccessibleRoleDescription("switch");
            setFocusTraversable(true);
        }

        public void setChecked(boolean checked) {
            if (this.checked != checked) {
                this.checked = checked;
                notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
            }
        }

        public boolean isChecked() {
            return checked;
        }

        public void setOnFire(Runnable onFire) {
            this.onFire = onFire;
            installKeyboardActivation(this, onFire);
        }

        @Override
        public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
            if (attribute == AccessibleAttribute.SELECTED) {
                return checked;
            }
            return super.queryAccessibleAttribute(attribute, parameters);
        }

        @Override
        public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
            if (action == AccessibleAction.FIRE && onFire != null) {
                onFire.run();
                return;
            }
            super.executeAccessibleAction(action, parameters);
        }
    }

    /**
     * Custom-drawn horizontal interactive container ({@link HBox}) supporting toggle, disclosure,
     * or button semantics with keyboard activation and screen-reader attributes.
     */
    public static final class AccessibleHBox extends HBox {
        private BooleanSupplier selectedSupplier;
        private BooleanSupplier expandedSupplier;
        private Runnable onFire;

        public AccessibleHBox(double spacing, Node... children) {
            super(spacing, children);
        }

        public void setSelectedSupplier(BooleanSupplier selectedSupplier) {
            this.selectedSupplier = selectedSupplier;
        }

        public void setExpandedSupplier(BooleanSupplier expandedSupplier) {
            this.expandedSupplier = expandedSupplier;
        }

        public void setOnFire(Runnable onFire) {
            this.onFire = onFire;
            installKeyboardActivation(this, onFire);
        }

        @Override
        public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
            if (attribute == AccessibleAttribute.SELECTED && selectedSupplier != null) {
                return selectedSupplier.getAsBoolean();
            }
            if (attribute == AccessibleAttribute.EXPANDED && expandedSupplier != null) {
                return expandedSupplier.getAsBoolean();
            }
            return super.queryAccessibleAttribute(attribute, parameters);
        }

        @Override
        public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
            if (onFire != null && (action == AccessibleAction.FIRE
                    || action == AccessibleAction.EXPAND
                    || action == AccessibleAction.COLLAPSE)) {
                onFire.run();
                return;
            }
            super.executeAccessibleAction(action, parameters);
        }
    }

    /**
     * Custom-drawn vertical interactive container ({@link VBox}) supporting toggle or button
     * semantics with keyboard activation and screen-reader attributes.
     */
    public static final class AccessibleVBox extends VBox {
        private BooleanSupplier selectedSupplier;
        private Runnable onFire;

        public AccessibleVBox(double spacing) {
            super(spacing);
        }

        public void setSelectedSupplier(BooleanSupplier selectedSupplier) {
            this.selectedSupplier = selectedSupplier;
        }

        public void setOnFire(Runnable onFire) {
            this.onFire = onFire;
            installKeyboardActivation(this, onFire);
        }

        @Override
        public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
            if (attribute == AccessibleAttribute.SELECTED && selectedSupplier != null) {
                return selectedSupplier.getAsBoolean();
            }
            return super.queryAccessibleAttribute(attribute, parameters);
        }

        @Override
        public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
            if (action == AccessibleAction.FIRE && onFire != null) {
                onFire.run();
                return;
            }
            super.executeAccessibleAction(action, parameters);
        }
    }
}
