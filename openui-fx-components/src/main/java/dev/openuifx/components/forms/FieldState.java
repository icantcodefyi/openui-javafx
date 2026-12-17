package dev.openuifx.components.forms;

import dev.openuifx.api.Binding;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.components.support.ComponentSupport;

/** Per-control state shared by fields that accept a two-way value binding. */
class FieldState {
    Props lastProps;
    RenderContext lastCtx;
    String fieldName = "";
    boolean syncing;
    private record Edit(long sequence, Object value) {}
    private Edit pending;
    private boolean provisionalName;
    private boolean applyingEdit;

    final boolean hasPendingEdit() {
        return applyingEdit || pending != null;
    }

    final void inheritEdit(FieldState previous) {
        pending = previous.pending;
        provisionalName = previous.provisionalName;
        fieldName = previous.fieldName;
    }

    final boolean acceptsName(String name) {
        return fieldName.equals(name) || (provisionalName && name.startsWith(fieldName));
    }

    /** Resolve item keys that were themselves incomplete when the user made a selection. */
    Object resolveEdit(Object value) { return value; }

    final Object updateField(Props props, RenderContext ctx) {
        String name = ComponentSupport.str(props, "name", "");
        if (!acceptsName(name) || pending != null && pending.sequence() < ctx.hostRevision()) pending = null;
        lastProps = props;
        lastCtx = ctx;
        fieldName = name;
        provisionalName = ctx.isStreaming() && (name.isBlank() || ctx.isProvisional(name));
        ComponentSupport.registerFormField(props, name, ctx);

        Binding binding = props.binding("value");
        applyingEdit = pending != null;
        if (pending != null) {
            Object value = resolveEdit(pending.value());
            pending = new Edit(pending.sequence(), value);
            if (provisionalName || binding != null && ctx.isProvisional(binding.stateName())) return value;
            if (binding != null || !ctx.isStreaming()) {
                pending = null;
                ComponentSupport.writeFieldValue(props, name, value, ctx);
            }
            return value;
        }
        // A snapshot may already contain the full target while the parser still sees its prefix.
        if (binding != null && ctx.isProvisional(binding.stateName())) {
            return ctx.read(ctx.hostTarget(binding, name));
        }
        return ComponentSupport.readFieldValue(props, name, ctx);
    }

    final void edit(Object value) {
        if (syncing || lastCtx == null) return;
        Binding binding = lastProps.binding("value");
        if (lastCtx.isStreaming() && (provisionalName || binding == null || lastCtx.isProvisional(binding.stateName()))) {
            pending = new Edit(lastCtx.nextEditSequence(), value);
            if (!provisionalName && binding == null && lastCtx.form() != null) {
                lastCtx.form().previewValue(fieldName, value);
            }
            return;
        }
        ComponentSupport.writeFieldValue(lastProps, fieldName, value, lastCtx);
    }
}
