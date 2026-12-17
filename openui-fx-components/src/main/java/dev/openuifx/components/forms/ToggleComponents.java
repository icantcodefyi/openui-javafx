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
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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

    private static final class MapToggleState {
        final Map<String, Boolean> values = new LinkedHashMap<>();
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

            Binding binding = node.props().binding("value");
            Object rawBound = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            Map<String, Object> boundMap = ComponentSupport.asMap(rawBound);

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
                } else if (binding != null) {
                    checked = defChecked;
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
            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            ComponentSupport.setStyleFlag(box, "openui-input-error", err != null && !err.isBlank());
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

            Binding binding = node.props().binding("value");
            Object current = ComponentSupport.readFieldValue(node.props(), state.fieldName, ctx);
            if (current != null && !String.valueOf(current).isEmpty()) {
                state.selected = String.valueOf(current);
            } else if (binding != null) {
                state.selected = ComponentSupport.strOrNull(node.props(), "defaultValue");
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
            String err = ComponentSupport.fieldError(state.fieldName, ctx);
            ComponentSupport.setStyleFlag(box, "openui-input-error", err != null && !err.isBlank());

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

            Binding binding = node.props().binding("value");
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
                } else if (binding != null) {
                    on = defChecked;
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
                    if (state.lastCtx != null && state.lastCtx.isStreaming()) return;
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
            ComponentSupport.applyStreamingState(box, ctx);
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
}
