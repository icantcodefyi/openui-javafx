package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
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

    static final class DateState extends FieldState {
        boolean range;
        DatePicker from;
        DatePicker to;
        final Label dash = new Label("to");
    }

    public static final class DatePickerComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            HBox box = new HBox(8);
            box.setAlignment(Pos.CENTER_LEFT);

            DateState state = new DateState();
            state.from = new DatePicker();
            state.from.getStyleClass().add("openui-datepicker");
            state.from.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(state.from, Priority.ALWAYS);

            box.getChildren().add(state.from);
            state.to = new DatePicker();
            state.to.getStyleClass().add("openui-datepicker");
            state.to.setPromptText("End date");
            state.to.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(state.to, Priority.ALWAYS);
            state.dash.getStyleClass().add("openui-form-hint");

            Runnable emitRange = () -> {
                if (state.syncing || state.lastCtx == null) return;
                Map<String, Object> val = new LinkedHashMap<>();
                val.put("from", state.from.getValue() != null ? state.from.getValue().toString() : null);
                val.put("to", state.to.getValue() != null ? state.to.getValue().toString() : null);
                state.edit(val);
            };
            state.from.valueProperty().addListener((obs, o, n) -> {
                if (state.syncing) return;
                if (!state.range) {
                    state.edit(n != null ? n.toString() : "");
                    return;
                }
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
            box.getProperties().put("openui.date.state", state);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof HBox box)) return false;
            DateState state = (DateState) box.getProperties().get("openui.date.state");
            if (state == null) return false;
            String mode = ComponentSupport.str(node.props(), "mode", "single");
            boolean range = "range".equalsIgnoreCase(mode) || (state.range && !"single".equalsIgnoreCase(mode));
            Object val = state.updateField(node.props(), ctx);
            if (state.range != range) {
                state.range = range;
                if (range) box.getChildren().addAll(state.dash, state.to);
                else box.getChildren().removeAll(state.dash, state.to);
                if (range && state.from.getValue() != null && state.from.getValue().toString().equals(val)) {
                    var dates = new LinkedHashMap<String, Object>();
                    dates.put("from", val);
                    dates.put("to", null);
                    state.edit(dates);
                    val = dates;
                } else if (!range && val instanceof Map<?, ?> dates) {
                    val = dates.containsKey("from") ? dates.get("from") : dates.get("start");
                    state.edit(val);
                }
            }
            state.from.setPromptText(range ? "Start date" : "YYYY-MM-DD");
            state.syncing = true;
            try {
                if (range) {
                    if (val instanceof Map<?, ?> m) {
                        Map<String, Object> map = ComponentSupport.asMap(m);
                        Object fromVal = map.containsKey("from") ? map.get("from") : map.get("start");
                        Object toVal = map.containsKey("to") ? map.get("to") : map.get("end");
                        parseDateInto(state.from, fromVal);
                        parseDateInto(state.to, toVal);
                    } else if (val instanceof List<?> list) {
                        parseDateInto(state.from, list.size() > 0 ? list.get(0) : null);
                        parseDateInto(state.to, list.size() > 1 ? list.get(1) : null);
                    } else if (val == null) {
                        parseDateInto(state.from, null);
                        parseDateInto(state.to, null);
                    }
                } else {
                    parseDateInto(state.from, val);
                }
            } finally {
                state.syncing = false;
            }

            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            boolean hasErr = err != null && !err.isBlank();
            ComponentSupport.setStyleFlag(state.from, "openui-input-error", hasErr);
            if (range) {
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

        private void parseDateInto(DatePicker dp, Object v) {
            // The committed value is separate from the editor's draft. Only change it
            // when the store differs, so a render echo leaves live typing intact.
            if (v == null || String.valueOf(v).trim().isEmpty()) {
                if (dp.getValue() != null) dp.setValue(null);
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
