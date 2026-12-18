package dev.openuifx.components.forms;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.MarkdownLabel;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.ResponsiveGridPane;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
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

    private static final class SelectionState extends FieldState {
        final Set<String> selected = new LinkedHashSet<>();
        String mode;
    }

    private static void syncSelectionState(SelectionState state, Props props, RenderContext ctx, String defaultMode) {
        String previous = state.mode;
        String mode = ComponentSupport.str(props, "type", "").toLowerCase(Locale.ROOT);
        if ("single".equals(mode) || "multiple".equals(mode)) state.mode = mode;
        else if (state.mode == null) state.mode = defaultMode;
        Object existing = state.updateField(props, ctx);
        boolean useDefault = existing == null && !state.hasPendingEdit()
                && (ctx.form() == null || !ctx.form().hasValue(state.fieldName));
        Object value = useDefault ? props.raw("defaultValue") : existing;
        state.selected.clear();
        if (value instanceof List<?> list) {
            for (Object item : list) if (item != null) state.selected.add(String.valueOf(item));
        } else if (value != null && !String.valueOf(value).isEmpty()) {
            state.selected.add(String.valueOf(value));
        }
        if ("single".equals(state.mode) && value instanceof List<?>) {
            // LinkedHashSet preserves click order. Keep the most recent selection.
            String last = null;
            for (String item : state.selected) last = item;
            state.selected.clear();
            if (last != null) state.selected.add(last);
            // Only a control whose own type turned from multiple to single narrows the stored list. Another
            // control on the same field, or one whose type has not streamed in yet, shows the last item.
            if (!useDefault && "multiple".equals(previous)) state.edit(last);
        }
        // A partial list or string must not become the next frame's stored selection.
        if (useDefault && !ctx.isStreaming() && !state.selected.isEmpty()) {
            ComponentSupport.writeFieldValue(props, state.fieldName, selectionValue(state), ctx);
        }
    }

    private static void toggleSelectionValue(SelectionState state, String value) {
        if ("single".equals(state.mode)) {
            boolean wasSelected = state.selected.contains(value);
            state.selected.clear();
            if (!wasSelected) state.selected.add(value);
        } else if (!state.selected.remove(value)) {
            state.selected.add(value);
        }
        state.commit(selectionValue(state));
    }

    private static Object selectionValue(SelectionState state) {
        return "single".equals(state.mode)
                ? (state.selected.isEmpty() ? null : state.selected.iterator().next())
                : new ArrayList<>(state.selected);
    }

    /** Renders {@code child}, if any, as a decorative node at the end of {@code kids}. */
    private static void addDecoration(List<Node> kids, UINode child, RenderContext ctx) {
        if (child == null) return;
        Node rendered = ctx.render(child);
        if (rendered == null) return;
        AccessibilitySupport.markDecorative(rendered);
        kids.add(rendered);
    }

    /** Shows a chip or card as selected, and tells assistive technology when that changes. */
    private static void markSelected(Node node, String styleClass, boolean selected) {
        boolean was = node.getStyleClass().contains(styleClass);
        ComponentSupport.setStyleFlag(node, styleClass, selected);
        if (was != selected) node.notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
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
            Map<String, ChipSlot> slots = new LinkedHashMap<>();
        }

        private void renderChips(FlowPane pane, SelectionState state, List<UINode> items, RenderContext ctx) {
            ChipsModel model = (ChipsModel) pane.getProperties().computeIfAbsent("openui.chips.model", k -> new ChipsModel());
            var next = new LinkedHashMap<String, ChipSlot>();
            List<Node> chips = new ArrayList<>(items.size());
            for (UINode item : items) {
                ChipSlot slot = model.slots.get(item.key());
                if (slot == null) slot = newChip(state, model);
                next.put(item.key(), slot);
                AccessibilitySupport.AccessibleHBox chip = slot.chip;
                slot.value = ComponentSupport.str(item.props(), "value", "");
                String label = ComponentSupport.str(item.props(), "label", slot.value);
                slot.disabled = ComponentSupport.bool(item.props(), "disabled", false);
                AccessibilitySupport.setAccessibleText(chip,
                        AccessibilitySupport.firstNonBlank(label, AccessibilitySupport.humanizeName(slot.value), "Option"));

                List<Node> kids = new ArrayList<>(2);
                addDecoration(kids, ComponentSupport.uiChild(item.props(), "icon"), ctx);
                if (!label.equals(slot.label.getText())) slot.label.setText(label);
                kids.add(slot.label);
                ComponentSupport.reconcileNodes(chip.getChildren(), kids);
                chip.setDisable(slot.disabled);
                ComponentSupport.applyStreamingState(chip, ctx);
                chips.add(chip);
            }
            model.slots = next;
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
                if (slot.disabled) return;
                toggleSelectionValue(state, slot.value);
                refreshChips(state, model);
            };
            chip.setOnMouseClicked(e -> doToggle.run());
            chip.setOnFire(doToggle);
            return slot;
        }

        private static void refreshChips(SelectionState state, ChipsModel model) {
            for (ChipSlot slot : model.slots.values()) {
                markSelected(slot.chip, "openui-chip-selected", state.selected.contains(slot.value));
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
            addDecoration(kids, ComponentSupport.uiChild(node.props(), "icon"), ctx);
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
            final MarkdownLabel title = new MarkdownLabel();
            final MarkdownLabel subtitle = new MarkdownLabel();
            String value = "";
            boolean disabled;
        }

        /** Latest frame's inputs, read by the handlers installed once per card. */
        private static final class CardsModel {
            Map<String, CardSlot> slots = new LinkedHashMap<>();
        }

        private void renderCards(ResponsiveGridPane pane, SelectionState state, List<UINode> items, RenderContext ctx) {
            CardsModel model = (CardsModel) pane.getProperties().computeIfAbsent("openui.optcards.model", k -> new CardsModel());
            var next = new LinkedHashMap<String, CardSlot>();
            List<Node> cards = new ArrayList<>(items.size());
            for (UINode item : items) {
                CardSlot slot = model.slots.get(item.key());
                if (slot == null) slot = newCard(state, model);
                next.put(item.key(), slot);
                AccessibilitySupport.AccessibleVBox card = slot.card;
                slot.value = ComponentSupport.str(item.props(), "value", "");
                String title = ComponentSupport.str(item.props(), "title", slot.value);
                String subtitle = ComponentSupport.str(item.props(), "subtitle", "");
                slot.disabled = ComponentSupport.bool(item.props(), "disabled", false);

                card.setAccessibleRole("single".equals(state.mode) ? AccessibleRole.RADIO_BUTTON : AccessibleRole.CHECK_BOX);
                AccessibilitySupport.setAccessibleText(card, AccessibilitySupport.firstNonBlank(
                        MarkdownLabel.plainText(title), AccessibilitySupport.humanizeName(slot.value), "Option"));
                AccessibilitySupport.setAccessibleHelp(card, MarkdownLabel.plainText(subtitle));

                List<Node> kids = new ArrayList<>(3);
                addDecoration(kids, ComponentSupport.uiChild(item.props(), "topContent"), ctx);
                slot.title.setMarkdown(title, ctx);
                kids.add(slot.title);
                if (!subtitle.isEmpty()) {
                    slot.subtitle.setMarkdown(subtitle, ctx);
                    kids.add(slot.subtitle);
                }
                ComponentSupport.reconcileNodes(card.getChildren(), kids);

                card.setDisable(slot.disabled);
                ComponentSupport.applyStreamingState(card, ctx);
                cards.add(card);
            }
            model.slots = next;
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
                if (slot.disabled) return;
                toggleSelectionValue(state, slot.value);
                refreshCards(state, model);
            };
            card.setOnMouseClicked(e -> doToggle.run());
            card.setOnFire(doToggle);
            return slot;
        }

        private static void refreshCards(SelectionState state, CardsModel model) {
            for (CardSlot slot : model.slots.values()) {
                markSelected(slot.card, "openui-option-card-selected", state.selected.contains(slot.value));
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
            addDecoration(kids, ComponentSupport.uiChild(node.props(), "topContent"), ctx);
            MarkdownLabel t = (MarkdownLabel) card.getProperties().computeIfAbsent("openui.optcard.title", k -> {
                MarkdownLabel l = new MarkdownLabel();
                l.getStyleClass().add("openui-option-card-title");
                l.setWrapText(true);
                return l;
            });
            t.setMarkdown(title, ctx);
            kids.add(t);
            if (!sub.isEmpty()) {
                MarkdownLabel s = (MarkdownLabel) card.getProperties().computeIfAbsent("openui.optcard.subtitle", k -> {
                    MarkdownLabel l = new MarkdownLabel();
                    l.getStyleClass().add("openui-option-card-subtitle");
                    l.setWrapText(true);
                    return l;
                });
                s.setMarkdown(sub, ctx);
                kids.add(s);
            }
            ComponentSupport.reconcileNodes(card.getChildren(), kids);
            card.setDisable(disabled);
            AccessibilitySupport.setAccessibleText(card, MarkdownLabel.plainText(title));
            AccessibilitySupport.setAccessibleHelp(card, MarkdownLabel.plainText(sub));
            return true;
        }
    }
}
