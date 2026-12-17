package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.ResponsiveGridPane;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * All 19 OpenUI Form components:
 * Form, FormControl, Label, Input, TextArea, Select, SelectItem, DatePicker, Slider,
 * CheckBoxGroup, CheckBoxItem, RadioGroup, RadioItem, SwitchGroup, SwitchItem,
 * Chips, ChipItem, OptionCards, OptionCard.
 */
public final class FormComponents {

    private FormComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Form", new FormComponent());
        registry.register("FormControl", new FormControlComponent());
        registry.register("Label", new LabelComponent());
        registry.register("Input", new InputComponent());
        registry.register("TextArea", new TextAreaComponent());
        registry.register("Select", new SelectComponent());
        registry.register("SelectItem", new SelectItemComponent());
        registry.register("DatePicker", new DatePickerComponent());
        registry.register("Slider", new SliderComponent());
        registry.register("CheckBoxGroup", new CheckBoxGroupComponent());
        registry.register("CheckBoxItem", new CheckBoxItemComponent());
        registry.register("RadioGroup", new RadioGroupComponent());
        registry.register("RadioItem", new RadioItemComponent());
        registry.register("SwitchGroup", new SwitchGroupComponent());
        registry.register("SwitchItem", new SwitchItemComponent());
        registry.register("Chips", new ChipsComponent());
        registry.register("ChipItem", new ChipItemComponent());
        registry.register("OptionCards", new OptionCardsComponent());
        registry.register("OptionCard", new OptionCardComponent());
    }

    // ── 47. Form ─────────────────────────────────────────────────────────────

    public static final class FormComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox root = new VBox(14);
            root.getStyleClass().add("openui-form");
            VBox fieldsBox = new VBox(12);
            HBox buttonsSlot = new HBox();
            root.getChildren().addAll(fieldsBox, buttonsSlot);
            root.getProperties().put("openui.form.fields", fieldsBox);
            root.getProperties().put("openui.form.buttons", buttonsSlot);
            update(root, node, ctx);
            return root;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox root)) return false;
            VBox fieldsBox = (VBox) root.getProperties().get("openui.form.fields");
            HBox buttonsSlot = (HBox) root.getProperties().get("openui.form.buttons");
            if (fieldsBox == null || buttonsSlot == null) return false;

            String formName = ComponentSupport.str(node.props(), "name", "");
            root.getProperties().put("openui.form.name", formName);
            root.setAccessibleRoleDescription("form");
            AccessibilitySupport.setAccessibleHelp(root,
                    formName.isBlank() ? null : "Form: " + AccessibilitySupport.humanizeName(formName));
            ComponentSupport.reconcileChildren(
                    fieldsBox.getChildren(),
                    ComponentSupport.uiChildren(node.props(), "fields"),
                    ctx
            );

            UINode btns = ComponentSupport.uiChild(node.props(), "buttons");
            if (btns != null) {
                Node rendered = ctx.render(btns);
                ComponentSupport.reconcileNodes(buttonsSlot.getChildren(), rendered != null ? List.of(rendered) : List.of());
                buttonsSlot.setVisible(rendered != null);
                buttonsSlot.setManaged(rendered != null);
            } else {
                buttonsSlot.getChildren().clear();
                buttonsSlot.setVisible(false);
                buttonsSlot.setManaged(false);
            }
            return true;
        }
    }

    // ── 48. FormControl ──────────────────────────────────────────────────────

    public static final class FormControlComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(5);
            box.getStyleClass().add("openui-form-control");

            Label label = new Label();
            label.getStyleClass().add("openui-label");
            label.setWrapText(true);

            VBox inputSlot = new VBox();

            Label hint = new Label();
            hint.getStyleClass().add("openui-form-hint");
            hint.setWrapText(true);

            HBox errorRow = new HBox(5);
            errorRow.getStyleClass().add("openui-form-error-row");
            errorRow.setAlignment(Pos.CENTER_LEFT);
            Label errorLbl = new Label();
            errorLbl.getStyleClass().add("openui-form-error");
            errorLbl.setWrapText(true);
            Node errIcon = IconGlyphs.createIcon("alert-circle", null, 13);
            AccessibilitySupport.markDecorative(errIcon);
            errorRow.getChildren().addAll(errIcon, errorLbl);

            box.getChildren().addAll(label, inputSlot, hint, errorRow);
            box.getProperties().put("openui.fc.label", label);
            box.getProperties().put("openui.fc.input", inputSlot);
            box.getProperties().put("openui.fc.hint", hint);
            box.getProperties().put("openui.fc.errRow", errorRow);
            box.getProperties().put("openui.fc.errLbl", errorLbl);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Label label = (Label) box.getProperties().get("openui.fc.label");
            VBox inputSlot = (VBox) box.getProperties().get("openui.fc.input");
            Label hint = (Label) box.getProperties().get("openui.fc.hint");
            HBox errorRow = (HBox) box.getProperties().get("openui.fc.errRow");
            Label errorLbl = (Label) box.getProperties().get("openui.fc.errLbl");
            if (label == null || inputSlot == null) return false;

            String lblText = ComponentSupport.str(node.props(), "label", "");
            if (!Objects.equals(box.getProperties().get("openui.fc.lbl"), lblText)) {
                box.getProperties().put("openui.fc.lbl", lblText);
                String upper = lblText.toUpperCase(Locale.ROOT);
                if (!upper.equals(label.getText())) label.setText(upper);
                AccessibilitySupport.setAccessibleText(label, lblText);
                boolean hasLbl = !lblText.isEmpty();
                if (label.isVisible() != hasLbl) label.setVisible(hasLbl);
                if (label.isManaged() != hasLbl) label.setManaged(hasLbl);
            }

            UINode inputNode = ComponentSupport.uiChild(node.props(), "input");
            String fieldName = inputNode != null ? ComponentSupport.str(inputNode.props(), "name", "") : "";
            Node renderedInput = inputNode != null ? ctx.render(inputNode) : null;
            ComponentSupport.reconcileNodes(
                    inputSlot.getChildren(),
                    renderedInput != null ? List.of(renderedInput) : List.of()
            );

            String hintText = ComponentSupport.str(node.props(), "hint", "");
            if (!Objects.equals(hint.getText(), hintText)) hint.setText(hintText);
            boolean hasHint = !hintText.isEmpty();
            if (hint.isVisible() != hasHint) hint.setVisible(hasHint);
            if (hint.isManaged() != hasHint) hint.setManaged(hasHint);

            String error = ComponentSupport.fieldError(fieldName, ctx);
            boolean hasError = error != null && !error.isBlank();
            String errText = hasError ? error : "";
            if (!Objects.equals(errorLbl.getText(), errText)) errorLbl.setText(errText);
            AccessibilitySupport.setAccessibleText(errorLbl, hasError ? "Error: " + error : "");
            if (errorRow.isVisible() != hasError) errorRow.setVisible(hasError);
            if (errorRow.isManaged() != hasError) errorRow.setManaged(hasError);
            if (renderedInput != null) {
                ComponentSupport.setStyleFlag(renderedInput, "openui-input-error", hasError);
                applyFormControlAccessibility(label, renderedInput, lblText, AccessibilitySupport.combineHelp(hintText, error));
            }
            return true;
        }

        private static void applyFormControlAccessibility(Label label, Node renderedInput, String lblText, String help) {
            if (renderedInput instanceof TextField || renderedInput instanceof TextArea || renderedInput instanceof ComboBox<?>) {
                if (!lblText.isBlank()) AccessibilitySupport.setAccessibleText(renderedInput, lblText);
                AccessibilitySupport.setAccessibleHelp(renderedInput, help);
                label.setLabelFor(renderedInput);
            } else if (renderedInput instanceof HBox && renderedInput.getProperties().get("openui.date.state") instanceof DateState ds) {
                if (ds.range) {
                    if (!lblText.isBlank()) {
                        AccessibilitySupport.setAccessibleText(ds.from, lblText + " start date");
                        AccessibilitySupport.setAccessibleText(ds.from.getEditor(), lblText + " start date");
                        AccessibilitySupport.setAccessibleText(ds.to, lblText + " end date");
                        AccessibilitySupport.setAccessibleText(ds.to.getEditor(), lblText + " end date");
                    }
                    AccessibilitySupport.setAccessibleHelp(ds.from, help);
                    AccessibilitySupport.setAccessibleHelp(ds.from.getEditor(), help);
                    AccessibilitySupport.setAccessibleHelp(ds.to, help);
                    AccessibilitySupport.setAccessibleHelp(ds.to.getEditor(), help);
                } else {
                    if (!lblText.isBlank()) {
                        AccessibilitySupport.setAccessibleText(ds.from, lblText);
                        AccessibilitySupport.setAccessibleText(ds.from.getEditor(), lblText);
                    }
                    AccessibilitySupport.setAccessibleHelp(ds.from, help);
                    AccessibilitySupport.setAccessibleHelp(ds.from.getEditor(), help);
                }
                label.setLabelFor(ds.from);
            } else if (renderedInput instanceof VBox && renderedInput.getProperties().get("openui.slider.state") instanceof SliderState ss) {
                if (!lblText.isBlank() && ss.titleLbl.getText().isBlank()) {
                    AccessibilitySupport.setAccessibleText(ss.slider, lblText);
                }
                if (help != null) {
                    AccessibilitySupport.setAccessibleHelp(ss.slider, help);
                }
                label.setLabelFor(ss.slider);
            } else {
                if (!lblText.isBlank()) {
                    renderedInput.setAccessibleRoleDescription(lblText + " group");
                }
                AccessibilitySupport.setAccessibleHelp(renderedInput, help);
                label.setLabelFor(renderedInput);
            }
        }
    }

    // ── 49. Label ────────────────────────────────────────────────────────────

    public static final class LabelComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            Label label = new Label();
            label.getStyleClass().add("openui-label");
            label.setWrapText(true);
            update(label, node, ctx);
            return label;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Label label)) return false;
            String rawText = ComponentSupport.str(node.props(), "text", "");
            String text = rawText.toUpperCase(Locale.ROOT);
            if (!Objects.equals(label.getText(), text)) label.setText(text);
            AccessibilitySupport.setAccessibleText(label, rawText);
            return true;
        }
    }

    // ── 50. Input ────────────────────────────────────────────────────────────

    private static final class TextInputState {
        boolean syncing;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName = "";
    }

    public static final class InputComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            String type = ComponentSupport.str(node.props(), "type", "text").toLowerCase();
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
            String type = ComponentSupport.str(node.props(), "type", "text").toLowerCase();
            boolean prevPw = "password".equals(tf.getProperties().get("openui.input.type"));
            if (prevPw != "password".equals(type)) return false;

            TextInputState state = (TextInputState) tf.getProperties().get("openui.input.state");
            if (state == null) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            String placeholder = ComponentSupport.str(node.props(), "placeholder", "");
            if (!Objects.equals(tf.getPromptText(), placeholder)) {
                tf.setPromptText(placeholder);
            }

            Object val = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            if (val != null) {
                state.syncing = true;
                try {
                    ComponentSupport.patchTextInput(tf, String.valueOf(val));
                } finally {
                    state.syncing = false;
                }
            }

            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            ComponentSupport.setStyleFlag(tf, "openui-input-error", err != null && !err.isBlank());
            AccessibilitySupport.setAccessibleText(tf,
                    AccessibilitySupport.firstNonBlank(placeholder, AccessibilitySupport.humanizeName(state.fieldName), "Text input"));
            AccessibilitySupport.setAccessibleHelp(tf, AccessibilitySupport.combineHelp(null, err));
            ComponentSupport.applyStreamingState(tf, ctx);
            return true;
        }
    }

    // ── 51. TextArea ─────────────────────────────────────────────────────────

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

            Object val = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            if (val != null) {
                state.syncing = true;
                try {
                    ComponentSupport.patchTextInput(ta, String.valueOf(val));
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

    // ── 52. Select & 53. SelectItem ──────────────────────────────────────────

    private record SelectOption(String value, String label) {
        @Override public String toString() { return label; }
    }

    private static final class SelectState {
        boolean syncing;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName = "";
        List<SelectOption> lastOptions = List.of();
    }

    public static final class SelectComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            ComboBox<SelectOption> cb = new ComboBox<>();
            cb.getStyleClass().add("openui-select");
            cb.setMaxWidth(Double.MAX_VALUE);

            cb.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(SelectOption item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label());
                }
            });
            cb.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(SelectOption item, boolean empty) {
                    super.updateItem(item, empty);
                    boolean isPlaceholder = empty || item == null;
                    setText(isPlaceholder ? cb.getPromptText() : item.label());
                    ComponentSupport.setStyleFlag(this, "openui-select-placeholder", isPlaceholder);
                }
            });

            SelectState state = new SelectState();
            cb.getProperties().put("openui.select.state", state);

            cb.valueProperty().addListener((obs, oldOpt, newOpt) -> {
                if (state.syncing || state.lastCtx == null || newOpt == null) return;
                ComponentSupport.writeFieldValue(state.lastProps, state.fieldName, newOpt.value(), state.lastCtx);
            });

            update(cb, node, ctx);
            return cb;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof ComboBox<?> rawCb)) return false;
            ComboBox<SelectOption> cb = (ComboBox<SelectOption>) rawCb;
            SelectState state = (SelectState) cb.getProperties().get("openui.select.state");
            if (state == null) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            String placeholder = ComponentSupport.str(node.props(), "placeholder", "Select...");
            if (!Objects.equals(cb.getPromptText(), placeholder)) cb.setPromptText(placeholder);

            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            List<SelectOption> options = new ArrayList<>(items.size());
            for (UINode item : items) {
                String v = ComponentSupport.str(item.props(), "value", "");
                String l = ComponentSupport.str(item.props(), "label", v);
                options.add(new SelectOption(v, l));
            }

            state.syncing = true;
            try {
                if (!Objects.equals(state.lastOptions, options)) {
                    SelectOption prevSel = cb.getValue();
                    state.lastOptions = options;
                    cb.getItems().setAll(options);
                    if (prevSel != null) {
                        options.stream().filter(o -> o.value().equals(prevSel.value()))
                                .findFirst().ifPresent(cb::setValue);
                    }
                }
                Object current = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
                if (current != null) {
                    String target = String.valueOf(current);
                    options.stream().filter(o -> o.value().equals(target))
                            .findFirst().ifPresent(opt -> {
                                if (!Objects.equals(cb.getValue(), opt)) cb.setValue(opt);
                            });
                }
            } finally {
                state.syncing = false;
            }

            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            ComponentSupport.setStyleFlag(cb, "openui-input-error", err != null && !err.isBlank());
            AccessibilitySupport.setAccessibleText(cb,
                    AccessibilitySupport.firstNonBlank(placeholder, AccessibilitySupport.humanizeName(state.fieldName), "Select"));
            AccessibilitySupport.setAccessibleHelp(cb, AccessibilitySupport.combineHelp(null, err));
            ComponentSupport.applyStreamingState(cb, ctx);
            return true;
        }
    }

    public static final class SelectItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            Label l = new Label();
            update(l, node, ctx);
            return l;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Label l)) return false;
            String text = ComponentSupport.str(node.props(), "label", "");
            l.setText(text);
            AccessibilitySupport.setAccessibleText(l, text);
            return true;
        }
    }

    // ── 54. DatePicker ───────────────────────────────────────────────────────

    private static final class DateState {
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
                state.from.valueProperty().addListener((obs, o, n) -> emitRange.run());
                state.to.valueProperty().addListener((obs, o, n) -> emitRange.run());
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

            Object val = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            state.syncing = true;
            try {
                if (range && val instanceof Map<?, ?> m) {
                    Map<String, Object> map = ComponentSupport.asMap(m);
                    parseDateInto(state.from, map.get("from"));
                    parseDateInto(state.to, map.get("to"));
                } else if (!range && val != null) {
                    parseDateInto(state.from, val);
                }
            } finally {
                state.syncing = false;
            }
            String baseName = AccessibilitySupport.firstNonBlank(AccessibilitySupport.humanizeName(state.fieldName), "Date");
            String errHelp = AccessibilitySupport.combineHelp(null, ComponentSupport.fieldError(state.fieldName, ctx));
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
            if (v == null || dp.isFocused()) return;
            try {
                LocalDate parsed = LocalDate.parse(String.valueOf(v).trim());
                if (!Objects.equals(dp.getValue(), parsed)) dp.setValue(parsed);
            } catch (Exception ignored) {}
        }
    }

    // ── 55. Slider ───────────────────────────────────────────────────────────

    private static final class SliderState {
        boolean syncing;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName = "";
        Slider slider;
        Label titleLbl;
        Label valueLbl;
    }

    public static final class SliderComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-slider-box");

            SliderState state = new SliderState();
            state.titleLbl = new Label();
            state.titleLbl.getStyleClass().add("openui-label");
            Region spacer = new Region();
            AccessibilitySupport.markDecorative(spacer);
            HBox.setHgrow(spacer, Priority.ALWAYS);
            state.valueLbl = new Label();
            state.valueLbl.getStyleClass().add("openui-slider-value");
            HBox header = new HBox(8, state.titleLbl, spacer, state.valueLbl);
            header.setAlignment(Pos.CENTER_LEFT);

            state.slider = new Slider(0, 100, 50);
            state.slider.setMaxWidth(Double.MAX_VALUE);
            state.slider.valueProperty().addListener((obs, o, n) -> {
                double v = n.doubleValue();
                state.valueLbl.setText(ComponentSupport.formatNumber(v));
                if (state.syncing || state.lastCtx == null) return;
                ComponentSupport.writeFieldValue(state.lastProps, state.fieldName, List.of(v), state.lastCtx);
            });

            box.getChildren().addAll(header, state.slider);
            box.getProperties().put("openui.slider.state", state);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            SliderState state = (SliderState) box.getProperties().get("openui.slider.state");
            if (state == null) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            double min = ComponentSupport.num(node.props(), "min", 0);
            double max = ComponentSupport.num(node.props(), "max", 100);
            if (max <= min) max = min + 1;
            double step = ComponentSupport.num(node.props(), "step", 1);
            String variant = ComponentSupport.str(node.props(), "variant", "continuous");
            String label = ComponentSupport.str(node.props(), "label", "");

            state.titleLbl.setText(label.toUpperCase(Locale.ROOT));
            AccessibilitySupport.setAccessibleText(state.titleLbl, label);
            state.titleLbl.setManaged(!label.isEmpty());
            state.titleLbl.setVisible(!label.isEmpty());
            state.titleLbl.setLabelFor(state.slider);

            String sliderName = AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(state.fieldName), "Slider");
            AccessibilitySupport.setAccessibleText(state.slider, sliderName);
            String rangeHint = "Range " + ComponentSupport.formatNumber(min) + " to " + ComponentSupport.formatNumber(max);
            AccessibilitySupport.setAccessibleHelp(state.slider,
                    AccessibilitySupport.combineHelp(rangeHint, ComponentSupport.fieldError(state.fieldName, ctx)));

            state.syncing = true;
            try {
                state.slider.setMin(min);
                state.slider.setMax(max);
                if (step > 0) {
                    state.slider.setBlockIncrement(step);
                    state.slider.setMajorTickUnit(Math.max(step, (max - min) / 5.0));
                }
                boolean discrete = "discrete".equalsIgnoreCase(variant);
                state.slider.setSnapToTicks(discrete);
                state.slider.setShowTickMarks(discrete);

                Double target = extractFirstNumber(ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx));
                if (target == null) {
                    target = extractFirstNumber(node.props().raw("defaultValue"));
                }
                if (target != null && !state.slider.isValueChanging()) {
                    double clamped = Math.max(min, Math.min(max, target));
                    state.slider.setValue(clamped);
                }
                state.valueLbl.setText(ComponentSupport.formatNumber(state.slider.getValue()));
            } finally {
                state.syncing = false;
            }
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }

        private Double extractFirstNumber(Object raw) {
            if (raw == null) return null;
            if (raw instanceof List<?> l && !l.isEmpty()) return ComponentSupport.toDouble(l.get(0));
            return ComponentSupport.toDouble(raw);
        }
    }

    // ── 56. CheckBoxGroup & 57. CheckBoxItem ─────────────────────────────────

    private static final class MapToggleState {
        final Map<String, Boolean> values = new LinkedHashMap<>();
        boolean userEdited;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName = "";
    }

    public static final class CheckBoxGroupComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-choice-group");
            box.getProperties().put("openui.cbg.state", new MapToggleState());
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            MapToggleState state = (MapToggleState) box.getProperties().get("openui.cbg.state");
            if (state == null) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            Map<String, Object> boundMap = ComponentSupport.asMap(
                    ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx));

            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            List<Node> rows = new ArrayList<>(items.size());
            for (int idx = 0; idx < items.size(); idx++) {
                UINode item = items.get(idx);
                String itemName = ComponentSupport.str(item.props(), "name", "");
                String label = ComponentSupport.str(item.props(), "label", itemName);
                String desc = ComponentSupport.str(item.props(), "description", "");
                boolean defChecked = ComponentSupport.bool(item.props(), "defaultChecked", false);

                boolean checked;
                if (boundMap.containsKey(itemName)) {
                    checked = ComponentSupport.isTruthy(boundMap.get(itemName));
                } else if (state.values.containsKey(itemName)) {
                    checked = state.values.get(itemName);
                } else {
                    checked = defChecked;
                }
                state.values.put(itemName, checked);

                CheckBox cb = new CheckBox();
                cb.setSelected(checked);
                cb.setDisable(ctx.isStreaming());
                AccessibilitySupport.setAccessibleText(cb,
                        AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(itemName), "Checkbox"));
                AccessibilitySupport.setAccessibleHelp(cb, desc);
                cb.selectedProperty().addListener((obs, o, n) -> {
                    state.userEdited = true;
                    state.values.put(itemName, n);
                    ComponentSupport.writeFieldValue(state.lastProps, state.fieldName,
                            new LinkedHashMap<>(state.values), state.lastCtx);
                });

                VBox text = new VBox(2);
                Label lbl = new Label(label);
                lbl.getStyleClass().add("openui-choice-label");
                lbl.setWrapText(true);
                lbl.setLabelFor(cb);
                text.getChildren().add(lbl);
                if (!desc.isEmpty()) {
                    Label d = new Label(desc);
                    d.getStyleClass().add("openui-choice-desc");
                    d.setWrapText(true);
                    text.getChildren().add(d);
                }
                HBox.setHgrow(text, Priority.ALWAYS);
                HBox row = new HBox(10, cb, text);
                row.getStyleClass().add("openui-choice-item");
                if (idx == items.size() - 1) row.getStyleClass().add("openui-choice-item-last");
                row.setAlignment(Pos.TOP_LEFT);
                rows.add(row);
            }

            box.getChildren().setAll(rows);
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }
    }

    public static final class CheckBoxItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            CheckBox cb = new CheckBox();
            cb.setSelected(ComponentSupport.bool(node.props(), "defaultChecked", false));
            update(cb, node, ctx);
            return cb;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof CheckBox cb)) return false;
            String label = ComponentSupport.str(node.props(), "label", "");
            String name = ComponentSupport.str(node.props(), "name", "");
            String desc = ComponentSupport.str(node.props(), "description", "");
            cb.setText(label);
            AccessibilitySupport.setAccessibleText(cb,
                    AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(name), "Checkbox"));
            AccessibilitySupport.setAccessibleHelp(cb, desc);
            return true;
        }
    }

    // ── 58. RadioGroup & 59. RadioItem ───────────────────────────────────────

    private record RadioItemSpec(String value, String label, String desc) {}
    private record RadioRenderKey(String selected, boolean streaming, List<RadioItemSpec> items) {}

    private static final class RadioState {
        String selected;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName = "";
        RadioRenderKey lastKey;
    }

    public static final class RadioGroupComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-choice-group");
            box.getProperties().put("openui.radio.state", new RadioState());
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            RadioState state = (RadioState) box.getProperties().get("openui.radio.state");
            if (state == null) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            Object current = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            if (current != null) {
                state.selected = String.valueOf(current);
            } else if (state.selected == null) {
                state.selected = ComponentSupport.strOrNull(node.props(), "defaultValue");
            }

            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            List<RadioItemSpec> specs = new ArrayList<>(items.size());
            for (UINode item : items) {
                String value = ComponentSupport.str(item.props(), "value", "");
                String label = ComponentSupport.str(item.props(), "label", value);
                String desc = ComponentSupport.str(item.props(), "description", "");
                specs.add(new RadioItemSpec(value, label, desc));
            }
            var key = new RadioRenderKey(state.selected, ctx.isStreaming(), specs);
            if (key.equals(state.lastKey)) {
                ComponentSupport.applyStreamingState(box, ctx);
                return true;
            }
            state.lastKey = key;

            ToggleGroup group = new ToggleGroup();
            List<Node> rows = new ArrayList<>(specs.size());
            for (int idx = 0; idx < specs.size(); idx++) {
                RadioItemSpec spec = specs.get(idx);
                String value = spec.value();
                String label = spec.label();
                String desc = spec.desc();

                RadioButton rb = new RadioButton();
                rb.setToggleGroup(group);
                rb.setUserData(value);
                rb.setSelected(Objects.equals(state.selected, value));
                rb.setDisable(ctx.isStreaming());
                AccessibilitySupport.setAccessibleText(rb,
                        AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(value), "Option"));
                AccessibilitySupport.setAccessibleHelp(rb, desc);

                VBox text = new VBox(2);
                Label lbl = new Label(label);
                lbl.getStyleClass().add("openui-choice-label");
                lbl.setWrapText(true);
                lbl.setLabelFor(rb);
                text.getChildren().add(lbl);
                if (!desc.isEmpty()) {
                    Label d = new Label(desc);
                    d.getStyleClass().add("openui-choice-desc");
                    d.setWrapText(true);
                    text.getChildren().add(d);
                }
                HBox.setHgrow(text, Priority.ALWAYS);
                HBox row = new HBox(10, rb, text);
                row.getStyleClass().add("openui-choice-item");
                if (idx == specs.size() - 1) row.getStyleClass().add("openui-choice-item-last");
                row.setAlignment(Pos.TOP_LEFT);
                row.setOnMouseClicked(e -> {
                    if (!state.lastCtx.isStreaming()) rb.setSelected(true);
                });
                rows.add(row);
            }

            group.selectedToggleProperty().addListener((obs, o, n) -> {
                if (n != null && n.getUserData() != null) {
                    state.selected = String.valueOf(n.getUserData());
                    state.lastKey = null;
                    ComponentSupport.writeFieldValue(state.lastProps, state.fieldName, state.selected, state.lastCtx);
                }
            });

            box.getChildren().setAll(rows);
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }
    }

    public static final class RadioItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            RadioButton rb = new RadioButton();
            update(rb, node, ctx);
            return rb;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof RadioButton rb)) return false;
            String label = ComponentSupport.str(node.props(), "label", "");
            String value = ComponentSupport.str(node.props(), "value", "");
            String desc = ComponentSupport.str(node.props(), "description", "");
            rb.setText(label);
            AccessibilitySupport.setAccessibleText(rb,
                    AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(value), "Option"));
            AccessibilitySupport.setAccessibleHelp(rb, desc);
            return true;
        }
    }

    // ── 60. SwitchGroup & 61. SwitchItem ─────────────────────────────────────

    public static final class SwitchGroupComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-choice-group");
            box.getProperties().put("openui.swg.state", new MapToggleState());
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            MapToggleState state = (MapToggleState) box.getProperties().get("openui.swg.state");
            if (state == null) return false;

            state.lastProps = node.props();
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(node.props(), "name", "");
            ComponentSupport.registerFormField(node.props(), state.fieldName, ctx);

            String variant = ComponentSupport.str(node.props(), "variant", "clear");
            ComponentSupport.setStyleFlag(box, "openui-card", !"clear".equalsIgnoreCase(variant));
            ComponentSupport.setVariantClass(box, "openui-card-", variant, "clear", "card", "sunk");

            Map<String, Object> boundMap = ComponentSupport.asMap(
                    ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx));

            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            List<Node> rows = new ArrayList<>(items.size());
            for (int idx = 0; idx < items.size(); idx++) {
                UINode item = items.get(idx);
                String itemName = ComponentSupport.str(item.props(), "name", "");
                String label = ComponentSupport.str(item.props(), "label", itemName);
                String desc = ComponentSupport.str(item.props(), "description", "");
                boolean defChecked = ComponentSupport.bool(item.props(), "defaultChecked", false);

                boolean on;
                if (boundMap.containsKey(itemName)) {
                    on = ComponentSupport.isTruthy(boundMap.get(itemName));
                } else if (state.values.containsKey(itemName)) {
                    on = state.values.get(itemName);
                } else {
                    on = defChecked;
                }
                state.values.put(itemName, on);

                VBox text = new VBox(2);
                Label lbl = new Label(label);
                lbl.getStyleClass().add("openui-choice-label");
                lbl.setWrapText(true);
                text.getChildren().add(lbl);
                if (!desc.isEmpty()) {
                    Label d = new Label(desc);
                    d.getStyleClass().add("openui-choice-desc");
                    d.setWrapText(true);
                    text.getChildren().add(d);
                }
                HBox.setHgrow(text, Priority.ALWAYS);

                AccessibilitySupport.AccessibleToggleSwitch toggle = buildToggleSwitch(on);
                AccessibilitySupport.setAccessibleText(toggle,
                        AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(itemName), "Switch"));
                AccessibilitySupport.setAccessibleHelp(toggle, desc);
                lbl.setLabelFor(toggle);
                ComponentSupport.applyStreamingState(toggle, ctx);
                Runnable doToggle = () -> {
                    if (ctx.isStreaming()) return;
                    boolean next = !Boolean.TRUE.equals(state.values.get(itemName));
                    state.values.put(itemName, next);
                    updateToggleVisual(toggle, next);
                    ComponentSupport.writeFieldValue(state.lastProps, state.fieldName,
                            new LinkedHashMap<>(state.values), state.lastCtx);
                };
                toggle.setOnMouseClicked(e -> doToggle.run());
                toggle.setOnFire(doToggle);

                HBox row = new HBox(12, text, toggle);
                row.getStyleClass().add("openui-choice-item");
                if (idx == items.size() - 1) row.getStyleClass().add("openui-choice-item-last");
                row.setAlignment(Pos.CENTER_LEFT);
                rows.add(row);
            }
            box.getChildren().setAll(rows);
            return true;
        }

        private AccessibilitySupport.AccessibleToggleSwitch buildToggleSwitch(boolean on) {
            AccessibilitySupport.AccessibleToggleSwitch track = new AccessibilitySupport.AccessibleToggleSwitch();
            track.getStyleClass().add("openui-switch-track");
            Rectangle thumb = new Rectangle(12, 12);
            thumb.setArcWidth(1);
            thumb.setArcHeight(1);
            thumb.getStyleClass().add("openui-switch-thumb");
            AccessibilitySupport.markDecorative(thumb);
            track.getChildren().add(thumb);
            updateToggleVisual(track, on);
            return track;
        }

        private void updateToggleVisual(AccessibilitySupport.AccessibleToggleSwitch track, boolean on) {
            ComponentSupport.setStyleFlag(track, "openui-switch-track-on", on);
            StackPane.setAlignment(track.getChildren().get(0), on ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            track.setChecked(on);
        }
    }

    public static final class SwitchItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            CheckBox cb = new CheckBox();
            cb.setSelected(ComponentSupport.bool(node.props(), "defaultChecked", false));
            cb.setAccessibleRoleDescription("switch");
            update(cb, node, ctx);
            return cb;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof CheckBox cb)) return false;
            String label = ComponentSupport.str(node.props(), "label", ComponentSupport.str(node.props(), "name", ""));
            String desc = ComponentSupport.str(node.props(), "description", "");
            cb.setText(label);
            cb.setAccessibleRoleDescription("switch");
            AccessibilitySupport.setAccessibleText(cb,
                    AccessibilitySupport.firstNonBlank(label, "Switch"));
            AccessibilitySupport.setAccessibleHelp(cb, desc);
            return true;
        }
    }

    // ── 62. Chips & 63. ChipItem ─────────────────────────────────────────────

    private static final class SelectionState {
        final Set<String> selected = new LinkedHashSet<>();
        boolean initialized;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName = "";
        String mode = "multiple";
    }

    private static void syncSelectionState(SelectionState state, Props props, RenderContext ctx, String defaultMode) {
        state.lastProps = props;
        state.lastCtx = ctx;
        state.fieldName = ComponentSupport.str(props, "name", "");
        state.mode = ComponentSupport.str(props, "type", defaultMode).toLowerCase();
        ComponentSupport.registerFormField(props, state.fieldName, ctx);

        Object existing = ComponentSupport.readFieldValue(props, state.fieldName, ctx);
        if (existing != null) {
            state.selected.clear();
            if (existing instanceof List<?> l) {
                for (Object o : l) if (o != null) state.selected.add(String.valueOf(o));
            } else if (!String.valueOf(existing).isEmpty()) {
                state.selected.add(String.valueOf(existing));
            }
            state.initialized = true;
        } else if (!state.initialized) {
            Object def = props.raw("defaultValue");
            if (def instanceof List<?> l) {
                for (Object o : l) if (o != null) state.selected.add(String.valueOf(o));
            } else if (def != null && !String.valueOf(def).isEmpty()) {
                state.selected.add(String.valueOf(def));
            }
            state.initialized = true;
            if (!state.selected.isEmpty()) {
                writeSelection(state);
            }
        }
    }

    private static void toggleSelectionValue(SelectionState state, String value) {
        if ("single".equals(state.mode)) {
            if (state.selected.contains(value)) {
                state.selected.clear();
            } else {
                state.selected.clear();
                state.selected.add(value);
            }
        } else {
            if (state.selected.contains(value)) state.selected.remove(value);
            else state.selected.add(value);
        }
        writeSelection(state);
    }

    private static void writeSelection(SelectionState state) {
        Object stored = "single".equals(state.mode)
                ? (state.selected.isEmpty() ? null : state.selected.iterator().next())
                : new ArrayList<>(state.selected);
        ComponentSupport.writeFieldValue(state.lastProps, state.fieldName, stored, state.lastCtx);
    }

    public static final class ChipsComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            FlowPane pane = new FlowPane(8, 8);
            pane.getStyleClass().add("openui-chips");
            pane.getProperties().put("openui.chips.state", new SelectionState());
            update(pane, node, ctx);
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof FlowPane pane)) return false;
            SelectionState state = (SelectionState) pane.getProperties().get("openui.chips.state");
            if (state == null) return false;

            syncSelectionState(state, node.props(), ctx, "multiple");
            renderChips(pane, state, ComponentSupport.uiChildren(node.props(), "items"), ctx);
            ComponentSupport.applyStreamingState(pane, ctx);
            return true;
        }

        private void renderChips(FlowPane pane, SelectionState state, List<UINode> items, RenderContext ctx) {
            List<Node> chips = new ArrayList<>(items.size());
            for (UINode item : items) {
                String value = ComponentSupport.str(item.props(), "value", "");
                String label = ComponentSupport.str(item.props(), "label", value);
                boolean disabled = ComponentSupport.bool(item.props(), "disabled", false);
                boolean selected = state.selected.contains(value);

                AccessibilitySupport.AccessibleHBox chip = new AccessibilitySupport.AccessibleHBox(6);
                chip.getStyleClass().add("openui-chip");
                if (selected) chip.getStyleClass().add("openui-chip-selected");
                chip.setAlignment(Pos.CENTER);
                chip.setAccessibleRole(AccessibleRole.TOGGLE_BUTTON);
                chip.setSelectedSupplier(() -> selected);
                AccessibilitySupport.setAccessibleText(chip,
                        AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(value), "Option"));

                UINode iconNode = ComponentSupport.uiChild(item.props(), "icon");
                if (iconNode != null) {
                    Node icon = ctx.render(iconNode);
                    if (icon != null) {
                        AccessibilitySupport.markDecorative(icon);
                        chip.getChildren().add(icon);
                    }
                }
                Label lbl = new Label(label);
                chip.getChildren().add(lbl);
                chip.setDisable(disabled || ctx.isStreaming());
                chip.setFocusTraversable(true);
                ComponentSupport.applyStreamingState(chip, ctx);
                Runnable doToggle = () -> {
                    if (disabled || ctx.isStreaming()) return;
                    toggleSelectionValue(state, value);
                    renderChips(pane, state, items, ctx);
                };
                chip.setOnMouseClicked(e -> doToggle.run());
                chip.setOnFire(doToggle);
                chips.add(chip);
            }
            pane.getChildren().setAll(chips);
        }
    }

    public static final class ChipItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            Label l = new Label();
            l.getStyleClass().add("openui-chip");
            update(l, node, ctx);
            return l;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Label l)) return false;
            String label = ComponentSupport.str(node.props(), "label", "");
            l.setText(label);
            AccessibilitySupport.setAccessibleText(l, label);
            return true;
        }
    }

    // ── 64. OptionCards & 65. OptionCard ─────────────────────────────────────

    public static final class OptionCardsComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            ResponsiveGridPane pane = new ResponsiveGridPane(180, 12, 12);
            pane.getStyleClass().add("openui-option-cards");
            pane.getProperties().put("openui.optcards.state", new SelectionState());
            update(pane, node, ctx);
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof ResponsiveGridPane pane)) return false;
            SelectionState state = (SelectionState) pane.getProperties().get("openui.optcards.state");
            if (state == null) return false;

            syncSelectionState(state, node.props(), ctx, "single");
            renderCards(pane, state, ComponentSupport.uiChildren(node.props(), "items"), ctx);
            return true;
        }

        private void renderCards(ResponsiveGridPane pane, SelectionState state, List<UINode> items, RenderContext ctx) {
            List<Node> cards = new ArrayList<>(items.size());
            for (UINode item : items) {
                String value = ComponentSupport.str(item.props(), "value", "");
                String title = ComponentSupport.str(item.props(), "title", value);
                String subtitle = ComponentSupport.str(item.props(), "subtitle", "");
                boolean disabled = ComponentSupport.bool(item.props(), "disabled", false);
                boolean selected = state.selected.contains(value);

                AccessibilitySupport.AccessibleVBox card = new AccessibilitySupport.AccessibleVBox(6);
                card.getStyleClass().add("openui-option-card");
                if (selected) card.getStyleClass().add("openui-option-card-selected");
                card.setMaxWidth(Double.MAX_VALUE);
                card.setAccessibleRole("single".equals(state.mode) ? AccessibleRole.RADIO_BUTTON : AccessibleRole.CHECK_BOX);
                card.setSelectedSupplier(() -> selected);
                AccessibilitySupport.setAccessibleText(card,
                        AccessibilitySupport.firstNonBlank(title, AccessibilitySupport.humanizeName(value), "Option"));
                AccessibilitySupport.setAccessibleHelp(card, subtitle);

                UINode top = ComponentSupport.uiChild(item.props(), "topContent");
                if (top != null) {
                    Node topNode = ctx.render(top);
                    if (topNode != null) {
                        AccessibilitySupport.markDecorative(topNode);
                        card.getChildren().add(topNode);
                    }
                }

                Label tLbl = new Label(title);
                tLbl.getStyleClass().add("openui-option-card-title");
                tLbl.setWrapText(true);
                card.getChildren().add(tLbl);

                if (!subtitle.isEmpty()) {
                    Label sLbl = new Label(subtitle);
                    sLbl.getStyleClass().add("openui-option-card-subtitle");
                    sLbl.setWrapText(true);
                    card.getChildren().add(sLbl);
                }

                card.setDisable(disabled || ctx.isStreaming());
                card.setFocusTraversable(true);
                ComponentSupport.applyStreamingState(card, ctx);
                Runnable doToggle = () -> {
                    if (disabled || ctx.isStreaming()) return;
                    toggleSelectionValue(state, value);
                    renderCards(pane, state, items, ctx);
                };
                card.setOnMouseClicked(e -> doToggle.run());
                card.setOnFire(doToggle);
                cards.add(card);
            }
            pane.getChildren().setAll(cards);
        }
    }

    public static final class OptionCardComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox card = new VBox(6);
            card.getStyleClass().add("openui-option-card");
            update(card, node, ctx);
            return card;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox card)) return false;
            String title = ComponentSupport.str(node.props(), "title", "");
            Label t = new Label(title);
            t.getStyleClass().add("openui-option-card-title");
            String sub = ComponentSupport.str(node.props(), "subtitle", "");
            AccessibilitySupport.setAccessibleText(card, title);
            AccessibilitySupport.setAccessibleHelp(card, sub);
            if (!sub.isEmpty()) {
                Label s = new Label(sub);
                s.getStyleClass().add("openui-option-card-subtitle");
                card.getChildren().setAll(t, s);
            } else {
                card.getChildren().setAll(t);
            }
            return true;
        }
    }
}
