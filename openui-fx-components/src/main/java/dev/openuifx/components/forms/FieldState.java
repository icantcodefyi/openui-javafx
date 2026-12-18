package dev.openuifx.components.forms;

import dev.openuifx.api.Binding;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Node;

/** Per-control state shared by fields that accept a two-way value binding. */
class FieldState {
    Props lastProps;
    RenderContext lastCtx;
    String fieldName = "";
    boolean syncing;
    private boolean provisionalName;
    // The name as last seen complete in this stream, or null.
    private String completeName;
    private boolean applyingEdit;

    final boolean hasPendingEdit() {
        return applyingEdit;
    }

    final boolean acceptsName(String name) {
        return fieldName.equals(name) || (provisionalName && name.startsWith(fieldName));
    }

    /** Resolve item keys that were themselves incomplete when the user made a selection. */
    Object resolveEdit(Object value) { return value; }

    final Object updateField(Props props, RenderContext ctx) {
        String name = ComponentSupport.str(props, "name", "");
        lastProps = props;
        lastCtx = ctx;
        fieldName = name;
        boolean streaming = ctx.isStreaming();
        // A streamed literal that closed stays closed. The same text still open at the end, as in a
        // second CheckBoxGroup("phone2, belongs to another call and leaves this complete name alone.
        boolean complete = streaming && name.equals(completeName);
        provisionalName = streaming && (name.isBlank() || !complete && ctx.isProvisional(name));
        completeName = streaming && !provisionalName ? name : null;
        ComponentSupport.registerFormField(props, name, ctx);

        Binding binding = props.binding("value");
        boolean partial = binding != null && ctx.isProvisional(binding.stateName());
        var draft = ctx.resolveEdit(name, binding, provisionalName || partial, this::resolveEdit);
        applyingEdit = draft != null;
        if (draft != null) {
            if (draft.commit()) ComponentSupport.writeFieldValue(props, name, draft.value(), ctx);
            return draft.value();
        }
        // A snapshot may already contain the full target while the parser still sees its prefix.
        if (partial) {
            return ctx.read(ctx.hostTarget(binding, name));
        }
        return ComponentSupport.readFieldValue(props, name, ctx);
    }

    final void edit(Object value) {
        if (syncing || lastCtx == null) return;
        Binding binding = lastProps.binding("value");
        if (lastCtx.isStreaming() && (provisionalName || binding == null || lastCtx.isProvisional(binding.stateName()))) {
            lastCtx.deferEdit(fieldName, provisionalName || binding != null, value);
            return;
        }
        ComponentSupport.writeFieldValue(lastProps, fieldName, value, lastCtx);
    }

    /** A user's committed choice: store it, then check it as react-ui does on commit. */
    final void commit(Object value) {
        if (syncing || lastCtx == null) return;
        edit(value);
        validate();
    }

    /** Checks the field against its rules now, unless the stream is still writing it. */
    final void validate() {
        if (lastCtx == null || fieldName.isBlank() || lastCtx.form() == null || lastCtx.isStreaming()) return;
        lastCtx.form().validateField(fieldName);
    }

    /** Flags {@code control} while the field has a message, and returns the message or null. */
    final String flagError(Node control, RenderContext ctx) {
        String err = ComponentSupport.fieldError(fieldName, ctx);
        ComponentSupport.setStyleFlag(control, "openui-input-error", err != null && !err.isBlank());
        return err;
    }

    /**
     * Flags an input-like control's error and names it for assistive technology: by its FormControl
     * label, else its placeholder, field name or {@code fallback}. Outside a FormControl, which
     * otherwise supplies it, the control also carries the hint and the message as help text.
     */
    final void describeInput(Node control, RenderContext ctx, String placeholder, String fallback, String hint) {
        String err = flagError(control, ctx);
        String formLabel = AccessibilitySupport.formLabel(control);
        AccessibilitySupport.setAccessibleText(control, AccessibilitySupport.firstNonBlank(formLabel, placeholder,
                AccessibilitySupport.humanizeName(fieldName), fallback));
        if (formLabel == null) AccessibilitySupport.setAccessibleHelp(control, AccessibilitySupport.combineHelp(hint, err));
    }

    /** Hides the field's message while the user works in it, as react-ui does on focus. */
    final void clearError() {
        if (lastCtx == null || fieldName.isBlank() || lastCtx.form() == null) return;
        lastCtx.form().clearError(fieldName);
    }
}
