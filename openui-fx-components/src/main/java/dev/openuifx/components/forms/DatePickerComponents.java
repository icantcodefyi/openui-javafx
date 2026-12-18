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

import javafx.util.StringConverter;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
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

    /**
     * Describes a picker and its text editor alike, as either can hold focus.
     *
     * @param name the accessible name, or null to keep the current one
     */
    static void describePicker(DatePicker picker, String name, String help) {
        if (name != null) {
            AccessibilitySupport.setAccessibleText(picker, name);
            AccessibilitySupport.setAccessibleText(picker.getEditor(), name);
        }
        AccessibilitySupport.setAccessibleHelp(picker, help);
        AccessibilitySupport.setAccessibleHelp(picker.getEditor(), help);
    }

    public static final class DatePickerComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            HBox box = new HBox(8);
            box.setAlignment(Pos.CENTER_LEFT);

            DateState state = new DateState();
            state.from = newPicker();
            box.getChildren().add(state.from);
            state.to = newPicker();
            state.to.setPromptText("End date");
            state.dash.getStyleClass().add("openui-form-hint");

            Runnable emitRange = () -> {
                if (state.syncing || state.lastCtx == null) return;
                Map<String, Object> val = new LinkedHashMap<>();
                val.put("from", state.from.getValue() != null ? state.from.getValue().toString() : null);
                val.put("to", state.to.getValue() != null ? state.to.getValue().toString() : null);
                state.commit(val);
            };
            state.from.valueProperty().addListener((obs, o, n) -> {
                if (state.syncing) return;
                if (!state.range) {
                    state.commit(n != null ? n.toString() : "");
                    return;
                }
                if (n != null && state.to.getValue() != null && n.isAfter(state.to.getValue())) {
                    setQuietly(state, state.to, n);
                }
                emitRange.run();
            });
            state.to.valueProperty().addListener((obs, o, n) -> {
                if (state.syncing) return;
                if (n != null && state.from.getValue() != null && n.isBefore(state.from.getValue())) {
                    setQuietly(state, state.from, n);
                }
                emitRange.run();
            });
            applyDeferred(state.from, state);
            applyDeferred(state.to, state);
            box.getProperties().put("openui.date.state", state);
            update(box, node, ctx);
            return box;
        }

        private static DatePicker newPicker() {
            DatePicker picker = new DatePicker();
            lenient(picker);
            picker.getStyleClass().add("openui-datepicker");
            picker.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(picker, Priority.ALWAYS);
            return picker;
        }

        /** Sets a picker's date without writing it back to the form. */
        private static void setQuietly(DateState state, DatePicker picker, LocalDate date) {
            state.syncing = true;
            try {
                picker.setValue(date);
            } finally {
                state.syncing = false;
            }
        }

        /**
         * Typed text commits when the editor loses focus. Accept the locale format or ISO
         * (the prompt shows YYYY-MM-DD) and keep the current date for anything else, where the
         * default converter would throw from a focus listener.
         */
        private static void lenient(DatePicker picker) {
            StringConverter<LocalDate> format = picker.getConverter();
            picker.setConverter(new StringConverter<>() {
                @Override public String toString(LocalDate date) { return format.toString(date); }

                @Override public LocalDate fromString(String text) {
                    if (text == null || text.isBlank()) return null;
                    try {
                        return format.fromString(text.strip());
                    } catch (DateTimeParseException localeFormat) {
                        try {
                            return LocalDate.parse(text.strip());
                        } catch (DateTimeParseException invalid) {
                            return picker.getValue();
                        }
                    }
                }
            });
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
                else {
                    // The end picker leaves with the range: a user typing there carries on in the start picker.
                    boolean focused = state.to.isFocused();
                    box.getChildren().removeAll(state.dash, state.to);
                    if (focused) state.from.requestFocus();
                }
                if (range && state.from.getValue() != null && state.from.getValue().toString().equals(val)) {
                    var dates = new LinkedHashMap<String, Object>();
                    dates.put("from", val);
                    dates.put("to", null);
                    state.edit(dates);
                    val = dates;
                } else if (!range && val instanceof Map<?, ?> dates) {
                    // A range turned single keeps its start date, or the end date when only that was picked.
                    Object from = dates.containsKey("from") ? dates.get("from") : dates.get("start");
                    val = from != null ? from : dates.containsKey("to") ? dates.get("to") : dates.get("end");
                    state.edit(val);
                }
            }
            state.from.setPromptText(range ? "Start date" : "YYYY-MM-DD");
            boolean streaming = ctx.isStreaming();
            state.syncing = true;
            try {
                if (range) {
                    if (val instanceof Map<?, ?> m) {
                        Map<String, Object> map = ComponentSupport.asMap(m);
                        Object fromVal = map.containsKey("from") ? map.get("from") : map.get("start");
                        Object toVal = map.containsKey("to") ? map.get("to") : map.get("end");
                        parseDateInto(state.from, fromVal, streaming);
                        parseDateInto(state.to, toVal, streaming);
                    } else if (val instanceof List<?> list) {
                        parseDateInto(state.from, list.size() > 0 ? list.get(0) : null, streaming);
                        parseDateInto(state.to, list.size() > 1 ? list.get(1) : null, streaming);
                    } else {
                        // A single value is the start date, and a malformed one clears it once finished.
                        parseDateInto(state.from, val, streaming);
                        parseDateInto(state.to, null, streaming);
                    }
                } else {
                    parseDateInto(state.from, val, streaming);
                }
            } finally {
                state.syncing = false;
            }

            String err = state.flagError(state.from, ctx);
            if (range) state.flagError(state.to, ctx);

            String baseName = AccessibilitySupport.firstNonBlank(AccessibilitySupport.humanizeName(state.fieldName), "Date");
            String errHelp = AccessibilitySupport.combineHelp(null, err);
            if (range) {
                describePicker(state.from, baseName + " start date", errHelp);
                describePicker(state.to, baseName + " end date", errHelp);
            } else {
                describePicker(state.from, baseName, errHelp);
            }
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }

        private void parseDateInto(DatePicker dp, Object v, boolean streaming) {
            // The committed value is separate from the editor's draft. Only change it
            // when the store differs, so a render echo leaves live typing intact.
            LocalDate parsed = null;
            if (v != null && !String.valueOf(v).trim().isEmpty()) {
                try {
                    parsed = LocalDate.parse(String.valueOf(v).trim());
                } catch (Exception malformed) {
                    // Keep the last date while a partial date streams in. Once finished, a
                    // malformed value shows as empty rather than as a date the state lacks.
                    if (streaming) return;
                }
            }
            if (Objects.equals(dp.getValue(), parsed)) {
                dp.getProperties().remove(DEFERRED);
                return;
            }
            // Text typed but not yet committed is a draft. A new value waits for the commit. The picker
            // owns focus while the user types: its editor only mirrors that, and not when the picker took
            // focus before its skin existed.
            if ((dp.isFocused() || dp.getEditor().isFocused())
                    && !dp.getEditor().getText().equals(dp.getConverter().toString(dp.getValue()))) {
                dp.getProperties().put(DEFERRED, new Object[]{parsed, dp.getValue()});
                return;
            }
            dp.getProperties().remove(DEFERRED);
            dp.setValue(parsed);
        }

        private static final String DEFERRED = "openui.date.deferred";

        /**
         * After a commit that left the value unchanged, apply a value that arrived while typing. A
         * scene the renderer moves to another window loses focus for a moment: the value keeps waiting.
         */
        private static void applyDeferred(DatePicker dp, DateState state) {
            dp.focusedProperty().addListener((obs, was, focused) -> {
                if (focused || ComponentSupport.sceneMoving(dp)) return;
                if (!(dp.getProperties().remove(DEFERRED) instanceof Object[] deferred)) return;
                // A commit of valid typed text changed the value and wins.
                if (!Objects.equals(dp.getValue(), deferred[1])) return;
                setQuietly(state, dp, (LocalDate) deferred[0]);
            });
        }
    }
}
