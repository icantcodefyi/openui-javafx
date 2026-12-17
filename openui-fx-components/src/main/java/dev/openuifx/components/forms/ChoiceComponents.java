package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.ResponsiveGridPane;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Single/multi-selection pill and card form controls:
 * Chips, ChipItem, OptionCards, OptionCard.
 */
public final class ChoiceComponents {

    private ChoiceComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Chips", new ChipsComponent());
        registry.register("ChipItem", new ChipItemComponent());
        registry.register("OptionCards", new OptionCardsComponent());
        registry.register("OptionCard", new OptionCardComponent());
    }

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
        state.mode = ComponentSupport.str(props, "type", defaultMode).toLowerCase(Locale.ROOT);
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
            HBox chip = new HBox(6);
            chip.getStyleClass().add("openui-chip");
            chip.setAlignment(Pos.CENTER);
            update(chip, node, ctx);
            return chip;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof HBox chip)) return false;
            String label = ComponentSupport.str(node.props(), "label", "");
            boolean disabled = ComponentSupport.bool(node.props(), "disabled", false);
            List<Node> kids = new ArrayList<>();
            UINode iconNode = ComponentSupport.uiChild(node.props(), "icon");
            if (iconNode != null) {
                Node icon = ctx.render(iconNode);
                if (icon != null) {
                    AccessibilitySupport.markDecorative(icon);
                    kids.add(icon);
                }
            }
            Label l = new Label(label);
            kids.add(l);
            chip.getChildren().setAll(kids);
            chip.setDisable(disabled);
            AccessibilitySupport.setAccessibleText(chip, label);
            return true;
        }
    }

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
            ComponentSupport.applyStreamingState(pane, ctx);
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
            String sub = ComponentSupport.str(node.props(), "subtitle", "");
            boolean disabled = ComponentSupport.bool(node.props(), "disabled", false);

            List<Node> kids = new ArrayList<>();
            UINode top = ComponentSupport.uiChild(node.props(), "topContent");
            if (top != null) {
                Node topNode = ctx.render(top);
                if (topNode != null) {
                    AccessibilitySupport.markDecorative(topNode);
                    kids.add(topNode);
                }
            }
            Label t = new Label(title);
            t.getStyleClass().add("openui-option-card-title");
            t.setWrapText(true);
            kids.add(t);
            if (!sub.isEmpty()) {
                Label s = new Label(sub);
                s.getStyleClass().add("openui-option-card-subtitle");
                s.setWrapText(true);
                kids.add(s);
            }
            card.getChildren().setAll(kids);
            card.setDisable(disabled);
            AccessibilitySupport.setAccessibleText(card, title);
            AccessibilitySupport.setAccessibleHelp(card, sub);
            return true;
        }
    }
}
