package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.ViewportVBox;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Form container and label components (Form, FormControl, Label) and registrar for all
 * 19 OpenUI Form components across focused control-family classes:
 * {@link TextInputComponents}, {@link SelectComponents}, {@link DatePickerComponents},
 * {@link SliderComponents}, {@link ToggleComponents}, and {@link ChoiceComponents}.
 */
public final class FormComponents {

    private FormComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Form", new FormComponent());
        registry.register("FormControl", new FormControlComponent());
        registry.register("Label", new LabelComponent());
        TextInputComponents.register(registry);
        SelectComponents.register(registry);
        DatePickerComponents.register(registry);
        SliderComponents.register(registry);
        ToggleComponents.register(registry);
        ChoiceComponents.register(registry);
    }

    // ── Form ─────────────────────────────────────────────────────────────────

    public static final class FormComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox root = new VBox(14);
            root.getStyleClass().add("openui-form");
            ViewportVBox fieldsBox = new ViewportVBox();
            fieldsBox.setSpacing(12);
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
            ViewportVBox fieldsBox = (ViewportVBox) root.getProperties().get("openui.form.fields");
            HBox buttonsSlot = (HBox) root.getProperties().get("openui.form.buttons");
            if (fieldsBox == null || buttonsSlot == null) return false;

            String formName = ComponentSupport.str(node.props(), "name", "");
            root.getProperties().put("openui.form.name", formName);
            root.setAccessibleRoleDescription("form");
            AccessibilitySupport.setAccessibleHelp(root,
                    formName.isBlank() ? null : "Form: " + AccessibilitySupport.humanizeName(formName));
            fieldsBox.setLogicalChildren(ComponentSupport.uiChildren(node.props(), "fields").stream()
                    .map(ctx::render).filter(Objects::nonNull).toList());

            UINode btns = ComponentSupport.uiChild(node.props(), "buttons");
            if (btns != null) {
                Node rendered = ctx.render(btns);
                ComponentSupport.reconcileNodes(buttonsSlot.getChildren(), rendered != null ? List.of(rendered) : List.of());
                // A Buttons call can arrive one chunk before its first Button.
                buttonsSlot.setMinHeight(ctx.isStreaming() ? 35 : Region.USE_COMPUTED_SIZE);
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

    // ── FormControl ──────────────────────────────────────────────────────────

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
                Object typeHint = renderedInput.getProperties().get(TextInputComponents.TYPE_HINT);
                String type = typeHint instanceof String t && !t.isBlank() ? t : null;
                AccessibilitySupport.setAccessibleHelp(renderedInput,
                        type == null ? help : help == null || help.isBlank() ? type : help + ". " + type);
                label.setLabelFor(renderedInput);
            } else if (renderedInput instanceof HBox
                    && renderedInput.getProperties().get("openui.date.state") instanceof DatePickerComponents.DateState ds) {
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
            } else if (renderedInput instanceof VBox
                    && renderedInput.getProperties().get("openui.slider.state") instanceof SliderComponents.SliderState ss) {
                if (ss.rangeMode) {
                    if (!lblText.isBlank() && ss.titleLbl.getText().isBlank()) {
                        ss.rangeSlider.applyAccessibility(lblText, help);
                    } else if (help != null) {
                        AccessibilitySupport.setAccessibleHelp(ss.rangeSlider.getLowThumb(), help);
                        AccessibilitySupport.setAccessibleHelp(ss.rangeSlider.getHighThumb(), help);
                    }
                    label.setLabelFor(ss.rangeSlider.getLowThumb());
                } else {
                    if (!lblText.isBlank() && ss.titleLbl.getText().isBlank()) {
                        AccessibilitySupport.setAccessibleText(ss.slider, lblText);
                    }
                    if (help != null) {
                        AccessibilitySupport.setAccessibleHelp(ss.slider, help);
                    }
                    label.setLabelFor(ss.slider);
                }
            } else {
                if (!lblText.isBlank()) {
                    renderedInput.setAccessibleRoleDescription(lblText + " group");
                }
                Object typeHint = renderedInput.getProperties().get(TextInputComponents.TYPE_HINT);
                String type = typeHint instanceof String t && !t.isBlank() ? t : null;
                AccessibilitySupport.setAccessibleHelp(renderedInput,
                        type == null ? help : help == null || help.isBlank() ? type : help + ". " + type);
                label.setLabelFor(renderedInput);
            }
        }
    }

    // ── Label ────────────────────────────────────────────────────────────────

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
}
