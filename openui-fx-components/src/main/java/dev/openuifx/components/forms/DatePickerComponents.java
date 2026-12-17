package dev.openuifx.components.forms;

import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * DatePicker form control supporting both "single" and "range" modes.
 */
public final class DatePickerComponents {

    private DatePickerComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("DatePicker", new DatePickerComponent());
    }

    static final class DateState {
        boolean syncing;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName = "";
        boolean range;
        DatePicker from;
        DatePicker to;
    }

    public static final class DatePickerComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            boolean range = "range".equalsIgnoreCase(ComponentSupport.str(node.props(), "mode", "single"));
            HBox box = new HBox(8);
            box.setAlignment(Pos.CENTER_LEFT);

            DateState state = new DateState();
            state.range = range;
            state.from = new DatePicker();
            state.from.getStyleClass().add("openui-datepicker");
            state.from.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(state.from, Priority.ALWAYS);

            if (range) {
                state.from.setPromptText("Start date");
                state.to = new DatePicker();
                state.to.getStyleClass().add("openui-datepicker");
                state.to.setPromptText("End date");
                state.to.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(state.to, Priority.ALWAYS);
                Label dash = new Label("to");
                dash.getStyleClass().add("openui-form-hint");
                box.getChildren().addAll(state.from, dash, state.to);

                Runnable emitRange = () -> {
                    if (state.syncing || state.lastCtx == null) return;
                    Map<String, Object> val = new LinkedHashMap<>();
                    val.put("from", state.from.getValue() != null ? state.from.getValue().toString() : null);
                    val.put("to", state.to.getValue() != null ? state.to.getValue().toString() : null);
                    ComponentSupport.writeFieldValue(state.lastProps, state.fieldName, val, state.lastCtx);
                };
                state.from.valueProperty().addListener((obs, o, n) -> {
                    if (state.syncing) return;
                    if (n != null && state.to.getValue() != null && n.isAfter(state.to.getValue())) {
                        state.syncing = true;
                        try {
                            state.to.setValue(n);
                        } finally {
                            state.syncing = false;
                        }
                    }
                    emitRange.run();
                });
                state.to.valueProperty().addListener((obs, o, n) -> {
                    if (state.syncing) return;
                    if (n != null && state.from.getValue() != null && n.isBefore(state.from.getValue())) {
                        state.syncing = true;
                        try {
                            state.from.setValue(n);
                        } finally {
                            state.syncing = false;
                        }
                    }
                    emitRange.run();
                });
            } else {
                state.from.setPromptText("YYYY-MM-DD");
                box.getChildren().add(state.from);
                state.from.valueProperty().addListener((obs, o, n) -> {
                    if (state.syncing || state.lastCtx == null) return;
                    ComponentSupport.writeFieldValue(state.lastProps, state.fieldName,
                            n != null ? n.toString() : "", state.lastCtx);
                });
            }

            box.getProperties().put("openui.date.state", state);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof HBox box)) return false;
            DateState state = (DateState) box.getProperties().get("openui.date.state");
            if (state == null) return false;
            boolean range = "range".equalsIgnoreCase(ComponentSupport.str(node.props(), "mode", "single"));
            if (state.range != range) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            Binding binding = node.props().binding("value");
            Object val = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            state.syncing = true;
            try {
                if (range) {
                    if (val instanceof Map<?, ?> m) {
                        Map<String, Object> map = ComponentSupport.asMap(m);
                        Object fromVal = map.containsKey("from") ? map.get("from") : map.get("start");
                        Object toVal = map.containsKey("to") ? map.get("to") : map.get("end");
                        parseDateInto(state.from, fromVal, true);
                        parseDateInto(state.to, toVal, true);
                    } else if (val instanceof List<?> list) {
                        parseDateInto(state.from, list.size() > 0 ? list.get(0) : null, true);
                        parseDateInto(state.to, list.size() > 1 ? list.get(1) : null, true);
                    } else if (binding != null && val == null) {
                        parseDateInto(state.from, null, true);
                        parseDateInto(state.to, null, true);
                    }
                } else {
                    if (val != null || binding != null) {
                        parseDateInto(state.from, val, binding != null);
                    }
                }
            } finally {
                state.syncing = false;
            }

            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            boolean hasErr = err != null && !err.isBlank();
            ComponentSupport.setStyleFlag(state.from, "openui-input-error", hasErr);
            if (state.to != null) {
                ComponentSupport.setStyleFlag(state.to, "openui-input-error", hasErr);
            }

            String baseName = AccessibilitySupport.firstNonBlank(AccessibilitySupport.humanizeName(state.fieldName), "Date");
            String errHelp = AccessibilitySupport.combineHelp(null, err);
            if (range) {
                AccessibilitySupport.setAccessibleText(state.from, baseName + " start date");
                AccessibilitySupport.setAccessibleText(state.from.getEditor(), baseName + " start date");
                AccessibilitySupport.setAccessibleHelp(state.from, errHelp);
                AccessibilitySupport.setAccessibleHelp(state.from.getEditor(), errHelp);
                AccessibilitySupport.setAccessibleText(state.to, baseName + " end date");
                AccessibilitySupport.setAccessibleText(state.to.getEditor(), baseName + " end date");
                AccessibilitySupport.setAccessibleHelp(state.to, errHelp);
                AccessibilitySupport.setAccessibleHelp(state.to.getEditor(), errHelp);
            } else {
                AccessibilitySupport.setAccessibleText(state.from, baseName);
                AccessibilitySupport.setAccessibleText(state.from.getEditor(), baseName);
                AccessibilitySupport.setAccessibleHelp(state.from, errHelp);
                AccessibilitySupport.setAccessibleHelp(state.from.getEditor(), errHelp);
            }
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }

        private void parseDateInto(DatePicker dp, Object v, boolean clearOnEmpty) {
            if (dp.isFocused()) return;
            if (v == null || String.valueOf(v).trim().isEmpty()) {
                if (clearOnEmpty && dp.getValue() != null) dp.setValue(null);
                return;
            }
            try {
                LocalDate parsed = LocalDate.parse(String.valueOf(v).trim());
                if (!Objects.equals(dp.getValue(), parsed)) dp.setValue(parsed);
            } catch (Exception ignored) {
                // ignore malformed or partial streaming date strings
            }
        }
    }
}
