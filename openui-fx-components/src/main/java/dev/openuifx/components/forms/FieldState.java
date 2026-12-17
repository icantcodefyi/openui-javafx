package dev.openuifx.components.forms;

import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.components.support.ComponentSupport;

import java.util.Objects;

/** Per-control state shared by fields that accept a two-way value binding. */
class FieldState {
    Props lastProps;
    RenderContext lastCtx;
    String fieldName = "";
    boolean syncing;
    private boolean pendingEdit;
    private Object editedValue;

    final boolean hasPendingEdit() {
        return pendingEdit;
    }

    final void inheritEdit(FieldState previous) {
        pendingEdit = previous.pendingEdit;
        editedValue = previous.editedValue;
    }

    final Object updateField(Props props, RenderContext ctx) {
        String name = ComponentSupport.str(props, "name", "");
        if (!name.equals(fieldName)) {
            pendingEdit = false;
            editedValue = null;
        }
        lastProps = props;
        lastCtx = ctx;
        fieldName = name;
        ComponentSupport.registerFormField(props, name, ctx);

        // Once the binding arrives, FormScope.value already reads its initializer.
        // Transfer the edit captured by the listener before reading from that binding.
        var binding = props.binding("value");
        if (pendingEdit && binding != null) {
            // The parser can expose an undeclared prefix ($c, $ci, ...) mid-token.
            // Keep the local edit until the target resolves or the stream finishes.
            if (ctx.isStreaming() && ctx.read(binding) == null) return editedValue;
            ComponentSupport.writeFieldValue(props, name, editedValue, ctx);
            pendingEdit = false;
            editedValue = null;
        }
        Object current = ComponentSupport.readFieldValue(props, name, ctx);
        if (pendingEdit) {
            if (ctx.form() == null || name.isBlank()) return editedValue;
            // A replacement form snapshot supersedes the edit, including a removed field.
            if (!Objects.equals(current, editedValue) || !ctx.form().hasValue(name)) {
                pendingEdit = false;
                editedValue = null;
            }
        }
        return current;
    }

    final void edit(Object value) {
        if (syncing || lastCtx == null) return;
        if (pendingEdit || lastProps.binding("value") == null) {
            pendingEdit = true;
            editedValue = value;
            if (lastProps.binding("value") != null) return;
        }
        ComponentSupport.writeFieldValue(lastProps, fieldName, value, lastCtx);
    }
}
