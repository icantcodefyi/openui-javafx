package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Toggle and choice-group form controls:
 * CheckBoxGroup, CheckBoxItem, RadioGroup, RadioItem, SwitchGroup, SwitchItem.
 */
public final class ToggleComponents {

    private ToggleComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("CheckBoxGroup", new CheckBoxGroupComponent());
        registry.register("CheckBoxItem", new CheckBoxItemComponent());
        registry.register("RadioGroup", new RadioGroupComponent());
        registry.register("RadioItem", new RadioItemComponent());
        registry.register("SwitchGroup", new SwitchGroupComponent());
        registry.register("SwitchItem", new SwitchItemComponent());
    }

    private enum Kind { CHECKBOX, RADIO, SWITCH }

    // Several partially streamed items may still have the same (often empty) key.
    private record ItemKey(String value, int occurrence) {}

    private static final class ChoiceRow {
        final Node control;
        final HBox box;
        final Label label = new Label();
        final Label description = new Label();
        final VBox text = new VBox(2, label);

        ChoiceRow(Node control) {
            this.control = control;
            label.getStyleClass().add("openui-choice-label");
            label.setWrapText(true);
            label.setLabelFor(control);
            description.getStyleClass().add("openui-choice-desc");
            description.setWrapText(true);
            HBox.setHgrow(text, Priority.ALWAYS);
            boolean isSwitch = control instanceof AccessibilitySupport.AccessibleToggleSwitch;
            box = isSwitch ? new HBox(12, text, control) : new HBox(10, control, text);
            box.setAlignment(isSwitch ? Pos.CENTER_LEFT : Pos.TOP_LEFT);
            box.getStyleClass().add("openui-choice-item");
        }

        void update(Props props, String value, boolean last) {
            String title = ComponentSupport.str(props, "label", value);
            String desc = ComponentSupport.str(props, "description", "");
            label.setText(title);
            description.setText(desc);
            if (desc.isEmpty()) text.getChildren().remove(description);
            else if (description.getParent() == null) text.getChildren().add(description);
            String fallback = control instanceof CheckBox ? "Checkbox" : control instanceof RadioButton ? "Option" : "Switch";
            AccessibilitySupport.setAccessibleText(control,
                    AccessibilitySupport.firstNonBlank(title, AccessibilitySupport.humanizeName(value), fallback));
            AccessibilitySupport.setAccessibleHelp(control, desc);
            ComponentSupport.setStyleFlag(box, "openui-choice-item-last", last);
        }
    }

    private static final class GroupState {
        final Map<String, Boolean> values = new LinkedHashMap<>();
        Map<ItemKey, ChoiceRow> rows = new LinkedHashMap<>();
        final ToggleGroup radios = new ToggleGroup();
        String selected;
        Props lastProps;
        RenderContext lastCtx;
        String fieldName;
        boolean syncing;

        void setChecked(String name, boolean checked) {
            if (syncing) return;
            values.put(name, checked);
            ComponentSupport.writeFieldValue(lastProps, fieldName, new LinkedHashMap<>(values), lastCtx);
        }
    }

    private abstract static class GroupComponent implements FxComponent {
        private final Kind kind;

        GroupComponent(Kind kind) {
            this.kind = kind;
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(kind == Kind.SWITCH ? 8 : 6);
            box.getStyleClass().add("openui-choice-group");
            GroupState state = new GroupState();
            box.getProperties().put(kind, state);
            if (kind == Kind.RADIO) {
                state.radios.selectedToggleProperty().addListener((obs, old, next) -> {
                    if (state.syncing || next == null) return;
                    state.selected = String.valueOf(next.getUserData());
                    ComponentSupport.writeFieldValue(state.lastProps, state.fieldName, state.selected, state.lastCtx);
                });
            }
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box) || !(box.getProperties().get(kind) instanceof GroupState state)) return false;
            Props props = node.props();
            state.lastProps = props;
            state.lastCtx = ctx;
            state.fieldName = ComponentSupport.str(props, "name", "");
            ComponentSupport.registerFormField(props, state.fieldName, ctx);

            boolean bound = props.binding("value") != null;
            Object current = ComponentSupport.readFieldValue(props, state.fieldName, ctx);
            if (kind == Kind.RADIO) {
                if (current != null && !String.valueOf(current).isEmpty()) {
                    state.selected = String.valueOf(current);
                } else if (bound || state.selected == null) {
                    state.selected = ComponentSupport.strOrNull(props, "defaultValue");
                }
            }
            if (kind == Kind.SWITCH) {
                String variant = ComponentSupport.str(props, "variant", "clear");
                ComponentSupport.setStyleFlag(box, "openui-card", !"clear".equalsIgnoreCase(variant));
                ComponentSupport.setVariantClass(box, "openui-card-", variant, "clear", "card", "sunk");
            } else {
                String err = ComponentSupport.fieldError(state.fieldName, ctx);
                ComponentSupport.setStyleFlag(box, "openui-input-error", err != null && !err.isBlank());
            }

            state.syncing = true;
            try {
                reconcileRows(box, state, ComponentSupport.asMap(current), bound);
            } finally {
                state.syncing = false;
            }
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }

        private void reconcileRows(VBox box, GroupState state, Map<String, Object> current, boolean bound) {
            var items = ComponentSupport.uiChildren(state.lastProps, "items");
            var occurrences = new HashMap<String, Integer>();
            var next = new LinkedHashMap<ItemKey, ChoiceRow>();
            for (UINode item : items) {
                Props props = item.props();
                String value = ComponentSupport.str(props, kind == Kind.RADIO ? "value" : "name", "");
                ItemKey key = new ItemKey(value, occurrences.merge(value, 1, Integer::sum));
                ChoiceRow row = state.rows.get(key);
                if (row == null) row = createRow(state, value);
                next.put(key, row);
                row.update(props, value, next.size() == items.size());
                if (row.control instanceof RadioButton radio) {
                    radio.setDisable(state.lastCtx.isStreaming());
                } else {
                    boolean fallback = ComponentSupport.bool(props, "defaultChecked", false);
                    boolean checked = current.containsKey(value) ? ComponentSupport.isTruthy(current.get(value))
                            : bound ? fallback : state.values.getOrDefault(value, fallback);
                    state.values.put(value, checked);
                    if (row.control instanceof CheckBox check) {
                        check.setDisable(state.lastCtx.isStreaming());
                        check.setSelected(checked);
                    } else {
                        var track = (AccessibilitySupport.AccessibleToggleSwitch) row.control;
                        updateToggleVisual(track, checked);
                        ComponentSupport.applyStreamingState(track, state.lastCtx);
                    }
                }
            }
            if (kind == Kind.RADIO) {
                // Arrow keys follow ToggleGroup order, which can change when a reference resolves.
                var buttons = next.values().stream().map(row -> (RadioButton) row.control).toList();
                var toggles = state.radios.getToggles();
                if (!toggles.equals(buttons)) toggles.setAll(buttons);
                state.radios.selectToggle(buttons.stream()
                        .filter(button -> Objects.equals(state.selected, button.getUserData())).findFirst().orElse(null));
            }
            state.values.keySet().retainAll(occurrences.keySet());
            state.rows = next;
            ComponentSupport.reconcileNodes(box.getChildren(), next.values().stream().<Node>map(row -> row.box).toList());
        }

        private ChoiceRow createRow(GroupState state, String value) {
            return switch (kind) {
                case CHECKBOX -> {
                    CheckBox check = new CheckBox();
                    check.selectedProperty().addListener((obs, old, next) -> state.setChecked(value, next));
                    yield new ChoiceRow(check);
                }
                case RADIO -> {
                    RadioButton radio = new RadioButton();
                    radio.setUserData(value);
                    ChoiceRow row = new ChoiceRow(radio);
                    row.box.setOnMouseClicked(e -> {
                        if (!state.lastCtx.isStreaming()) radio.setSelected(true);
                    });
                    yield row;
                }
                case SWITCH -> {
                    var track = buildToggleSwitch();
                    Runnable toggle = () -> {
                        if (state.lastCtx.isStreaming() || state.syncing) return;
                        boolean checked = !track.isChecked();
                        updateToggleVisual(track, checked);
                        state.setChecked(value, checked);
                    };
                    track.setOnMouseClicked(e -> toggle.run());
                    track.setOnFire(toggle);
                    yield new ChoiceRow(track);
                }
            };
        }

        private AccessibilitySupport.AccessibleToggleSwitch buildToggleSwitch() {
            AccessibilitySupport.AccessibleToggleSwitch track = new AccessibilitySupport.AccessibleToggleSwitch();
            track.getStyleClass().add("openui-switch-track");
            Rectangle thumb = new Rectangle(12, 12);
            thumb.setArcWidth(1);
            thumb.setArcHeight(1);
            thumb.getStyleClass().add("openui-switch-thumb");
            AccessibilitySupport.markDecorative(thumb);
            track.getChildren().add(thumb);
            return track;
        }

        private void updateToggleVisual(AccessibilitySupport.AccessibleToggleSwitch track, boolean on) {
            ComponentSupport.setStyleFlag(track, "openui-switch-track-on", on);
            StackPane.setAlignment(track.getChildren().get(0), on ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            track.setChecked(on);
        }
    }

    public static final class CheckBoxGroupComponent extends GroupComponent {
        public CheckBoxGroupComponent() { super(Kind.CHECKBOX); }
    }

    public static final class RadioGroupComponent extends GroupComponent {
        public RadioGroupComponent() { super(Kind.RADIO); }
    }

    public static final class SwitchGroupComponent extends GroupComponent {
        public SwitchGroupComponent() { super(Kind.SWITCH); }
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
}
