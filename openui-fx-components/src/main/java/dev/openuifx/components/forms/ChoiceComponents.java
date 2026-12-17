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

        private static final class ChipSlot {
            final AccessibilitySupport.AccessibleHBox chip = new AccessibilitySupport.AccessibleHBox(6);
            final Label label = new Label();
            String value = "";
            boolean disabled;
        }

        /** Latest frame's inputs, read by the handlers installed once per chip. */
        private static final class ChipsModel {
            final List<ChipSlot> slots = new ArrayList<>();
            RenderContext ctx;
        }

        private void renderChips(FlowPane pane, SelectionState state, List<UINode> items, RenderContext ctx) {
            ChipsModel model = (ChipsModel) pane.getProperties().computeIfAbsent("openui.chips.model", k -> new ChipsModel());
            model.ctx = ctx;
            while (model.slots.size() > items.size()) model.slots.remove(model.slots.size() - 1);
            List<Node> chips = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                UINode item = items.get(i);
                if (i == model.slots.size()) model.slots.add(newChip(state, model));
                ChipSlot slot = model.slots.get(i);
                AccessibilitySupport.AccessibleHBox chip = slot.chip;
                slot.value = ComponentSupport.str(item.props(), "value", "");
                String label = ComponentSupport.str(item.props(), "label", slot.value);
                slot.disabled = ComponentSupport.bool(item.props(), "disabled", false);
                AccessibilitySupport.setAccessibleText(chip,
                        AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(slot.value), "Option"));

                List<Node> kids = new ArrayList<>(2);
                UINode iconNode = ComponentSupport.uiChild(item.props(), "icon");
                if (iconNode != null) {
                    Node icon = ctx.render(iconNode);
                    if (icon != null) {
                        AccessibilitySupport.markDecorative(icon);
                        kids.add(icon);
                    }
                }
                if (!label.equals(slot.label.getText())) slot.label.setText(label);
                kids.add(slot.label);
                ComponentSupport.reconcileNodes(chip.getChildren(), kids);
                chip.setDisable(slot.disabled || ctx.isStreaming());
                ComponentSupport.applyStreamingState(chip, ctx);
                chips.add(chip);
            }
            refreshChips(state, model);
            ComponentSupport.reconcileNodes(pane.getChildren(), chips);
        }

        private static ChipSlot newChip(SelectionState state, ChipsModel model) {
            ChipSlot slot = new ChipSlot();
            AccessibilitySupport.AccessibleHBox chip = slot.chip;
            chip.getStyleClass().add("openui-chip");
            chip.setAlignment(Pos.CENTER);
            chip.setAccessibleRole(AccessibleRole.TOGGLE_BUTTON);
            chip.setSelectedSupplier(() -> state.selected.contains(slot.value));
            chip.setFocusTraversable(true);
            Runnable doToggle = () -> {
                if (slot.disabled || model.ctx == null || model.ctx.isStreaming()) return;
                toggleSelectionValue(state, slot.value);
                refreshChips(state, model);
            };
            chip.setOnMouseClicked(e -> doToggle.run());
            chip.setOnFire(doToggle);
            return slot;
        }

        private static void refreshChips(SelectionState state, ChipsModel model) {
            for (ChipSlot slot : model.slots) {
                boolean selected = state.selected.contains(slot.value);
                boolean was = slot.chip.getStyleClass().contains("openui-chip-selected");
                ComponentSupport.setStyleFlag(slot.chip, "openui-chip-selected", selected);
                if (was != selected) slot.chip.notifyAccessibleAttributeChanged(javafx.scene.AccessibleAttribute.SELECTED);
            }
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
            Label l = (Label) chip.getProperties().computeIfAbsent("openui.chip.label", k -> new Label());
            if (!label.equals(l.getText())) l.setText(label);
            kids.add(l);
            ComponentSupport.reconcileNodes(chip.getChildren(), kids);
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

        private static final class CardSlot {
            final AccessibilitySupport.AccessibleVBox card = new AccessibilitySupport.AccessibleVBox(6);
            final Label title = new Label();
            final Label subtitle = new Label();
            String value = "";
            boolean disabled;
        }

        /** Latest frame's inputs, read by the handlers installed once per card. */
        private static final class CardsModel {
            final List<CardSlot> slots = new ArrayList<>();
            RenderContext ctx;
        }

        private void renderCards(ResponsiveGridPane pane, SelectionState state, List<UINode> items, RenderContext ctx) {
            CardsModel model = (CardsModel) pane.getProperties().computeIfAbsent("openui.optcards.model", k -> new CardsModel());
            model.ctx = ctx;
            while (model.slots.size() > items.size()) model.slots.remove(model.slots.size() - 1);
            List<Node> cards = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                UINode item = items.get(i);
                if (i == model.slots.size()) model.slots.add(newCard(state, model));
                CardSlot slot = model.slots.get(i);
                AccessibilitySupport.AccessibleVBox card = slot.card;
                slot.value = ComponentSupport.str(item.props(), "value", "");
                String title = ComponentSupport.str(item.props(), "title", slot.value);
                String subtitle = ComponentSupport.str(item.props(), "subtitle", "");
                slot.disabled = ComponentSupport.bool(item.props(), "disabled", false);

                card.setAccessibleRole("single".equals(state.mode) ? AccessibleRole.RADIO_BUTTON : AccessibleRole.CHECK_BOX);
                AccessibilitySupport.setAccessibleText(card,
                        AccessibilitySupport.firstNonBlank(title, AccessibilitySupport.humanizeName(slot.value), "Option"));
                AccessibilitySupport.setAccessibleHelp(card, subtitle);

                List<Node> kids = new ArrayList<>(3);
                UINode top = ComponentSupport.uiChild(item.props(), "topContent");
                if (top != null) {
                    Node topNode = ctx.render(top);
                    if (topNode != null) {
                        AccessibilitySupport.markDecorative(topNode);
                        kids.add(topNode);
                    }
                }
                if (!title.equals(slot.title.getText())) slot.title.setText(title);
                kids.add(slot.title);
                if (!subtitle.isEmpty()) {
                    if (!subtitle.equals(slot.subtitle.getText())) slot.subtitle.setText(subtitle);
                    kids.add(slot.subtitle);
                }
                ComponentSupport.reconcileNodes(card.getChildren(), kids);

                card.setDisable(slot.disabled || ctx.isStreaming());
                ComponentSupport.applyStreamingState(card, ctx);
                cards.add(card);
            }
            refreshCards(state, model);
            ComponentSupport.reconcileNodes(pane.getChildren(), cards);
        }

        private static CardSlot newCard(SelectionState state, CardsModel model) {
            CardSlot slot = new CardSlot();
            AccessibilitySupport.AccessibleVBox card = slot.card;
            card.getStyleClass().add("openui-option-card");
            card.setMaxWidth(Double.MAX_VALUE);
            card.setSelectedSupplier(() -> state.selected.contains(slot.value));
            card.setFocusTraversable(true);
            slot.title.getStyleClass().add("openui-option-card-title");
            slot.title.setWrapText(true);
            slot.subtitle.getStyleClass().add("openui-option-card-subtitle");
            slot.subtitle.setWrapText(true);
            Runnable doToggle = () -> {
                if (slot.disabled || model.ctx == null || model.ctx.isStreaming()) return;
                toggleSelectionValue(state, slot.value);
                refreshCards(state, model);
            };
            card.setOnMouseClicked(e -> doToggle.run());
            card.setOnFire(doToggle);
            return slot;
        }

        private static void refreshCards(SelectionState state, CardsModel model) {
            for (CardSlot slot : model.slots) {
                boolean selected = state.selected.contains(slot.value);
                boolean was = slot.card.getStyleClass().contains("openui-option-card-selected");
                ComponentSupport.setStyleFlag(slot.card, "openui-option-card-selected", selected);
                if (was != selected) slot.card.notifyAccessibleAttributeChanged(javafx.scene.AccessibleAttribute.SELECTED);
            }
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
            Label t = (Label) card.getProperties().computeIfAbsent("openui.optcard.title", k -> {
                Label l = new Label();
                l.getStyleClass().add("openui-option-card-title");
                l.setWrapText(true);
                return l;
            });
            if (!title.equals(t.getText())) t.setText(title);
            kids.add(t);
            if (!sub.isEmpty()) {
                Label s = (Label) card.getProperties().computeIfAbsent("openui.optcard.subtitle", k -> {
                    Label l = new Label();
                    l.getStyleClass().add("openui-option-card-subtitle");
                    l.setWrapText(true);
                    return l;
                });
                if (!sub.equals(s.getText())) s.setText(sub);
                kids.add(s);
            }
            ComponentSupport.reconcileNodes(card.getChildren(), kids);
            card.setDisable(disabled);
            AccessibilitySupport.setAccessibleText(card, title);
            AccessibilitySupport.setAccessibleHelp(card, sub);
            return true;
        }
    }
}
