package dev.openuifx.components.forms;

import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Dropdown select form controls: Select and SelectItem.
 */
public final class SelectComponents {

    private SelectComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Select", new SelectComponent());
        registry.register("SelectItem", new SelectItemComponent());
    }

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

            String size = ComponentSupport.str(node.props(), "size", "medium").toLowerCase(Locale.ROOT);
            ComponentSupport.setVariantClass(cb, "openui-select-", size, "small", "medium", "large");

            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            List<SelectOption> options = new ArrayList<>(items.size());
            for (UINode item : items) {
                String v = ComponentSupport.str(item.props(), "value", "");
                String l = ComponentSupport.str(item.props(), "label", v);
                options.add(new SelectOption(v, l));
            }

            Binding binding = node.props().binding("value");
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
                if (current != null && !String.valueOf(current).isEmpty()) {
                    String target = String.valueOf(current);
                    options.stream().filter(o -> o.value().equals(target))
                            .findFirst().ifPresentOrElse(
                                    opt -> { if (!Objects.equals(cb.getValue(), opt)) cb.setValue(opt); },
                                    () -> { if (binding != null && cb.getValue() != null) cb.setValue(null); }
                            );
                } else if (binding != null && cb.getValue() != null) {
                    cb.setValue(null);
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
}
