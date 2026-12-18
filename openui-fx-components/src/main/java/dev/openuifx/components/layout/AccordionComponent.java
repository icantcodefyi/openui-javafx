package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Objects;

import static dev.openuifx.components.layout.LayoutComponents.itemValue;
import static dev.openuifx.components.layout.LayoutComponents.remapSelection;

/** Accordion: collapsible sections, one open at a time. */
public final class AccordionComponent implements FxComponent {
    private static final class AccordionState {
        String openValue;
        boolean userInteracted;
        boolean streaming;
        int prevItemCount = -1;
        int autoOpenIndex = -1;
        List<UINode> lastItems = List.of();
        RenderContext lastCtx;
        final VBox root;

        AccordionState(VBox root) {
            this.root = root;
        }
    }

    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox root = new VBox(0);
        root.getStyleClass().add("openui-accordion");
        var state = new AccordionState(root);
        root.getProperties().put("openui.accordion.state", state);
        root.addEventHandler(RenderContext.FIELD_EDIT, event -> state.userInteracted = true);
        update(root, node, ctx);
        return root;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox root)) return false;
        Object stObj = root.getProperties().get("openui.accordion.state");
        if (!(stObj instanceof AccordionState state)) return false;
        if (ComponentSupport.panelHasFocus(root, "openui-accordion-body")) state.userInteracted = true;

        List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
        if (state.userInteracted && state.streaming) {
            state.openValue = remapSelection(state.lastItems, items, state.openValue, "acc-");
        }
        state.streaming = ctx.isStreaming();
        state.lastItems = items;
        state.lastCtx = ctx;

        if (!state.userInteracted) {
            if (!state.streaming) {
                // A finished answer opens its first section, as the same answer rendered at once does.
                state.autoOpenIndex = items.isEmpty() ? -1 : 0;
            } else if (state.prevItemCount < 0) {
                if (!items.isEmpty()) state.autoOpenIndex = 0;
            } else if (items.size() > state.prevItemCount) {
                state.autoOpenIndex = items.size() - 1;
            }
            if (state.autoOpenIndex >= 0 && state.autoOpenIndex < items.size()) {
                state.openValue = itemValue(items, state.autoOpenIndex, "acc-");
            }
        }
        state.prevItemCount = items.size();

        renderItems(state);
        ComponentSupport.applyStreamingState(root, ctx);
        return true;
    }

    private void renderItems(AccordionState state) {
        int count = state.lastItems.size();
        var rootChildren = state.root.getChildren();
        for (int i = 0; i < count; i++) {
            UINode item = state.lastItems.get(i);
            String val = itemValue(state.lastItems, i, "acc-");
            String title = ComponentSupport.str(item.props(), "trigger", val);
            boolean expanded = val.equals(state.openValue);
            boolean isLast = (i == count - 1);

            VBox card;
            Label titleLbl;
            StackPane chevron;
            AccessibilitySupport.AccessibleHBox header;
            VBox body;
            if (i < rootChildren.size() && rootChildren.get(i) instanceof VBox existingCard
                    && existingCard.getProperties().get("openui.acc.title") instanceof Label existingTitle) {
                card = existingCard;
                titleLbl = existingTitle;
                chevron = (StackPane) card.getProperties().get("openui.acc.chevron");
                header = (AccessibilitySupport.AccessibleHBox) card.getProperties().get("openui.acc.header");
                body = (VBox) card.getProperties().get("openui.acc.body");
            } else {
                card = new VBox();
                card.getStyleClass().add("openui-accordion-item");
                titleLbl = new Label();
                titleLbl.getStyleClass().add("openui-accordion-title");
                titleLbl.setWrapText(true);
                titleLbl.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(titleLbl, Priority.ALWAYS);

                chevron = IconGlyphs.createIcon("chevron-down", null, 15);
                AccessibilitySupport.markDecorative(chevron);
                header = new AccessibilitySupport.AccessibleHBox(12, titleLbl, chevron);
                header.getStyleClass().add("openui-accordion-trigger");
                header.setAlignment(Pos.CENTER_LEFT);
                header.setFocusTraversable(true);
                header.setAccessibleRole(AccessibleRole.BUTTON);
                header.setAccessibleRoleDescription("accordion header");

                body = new VBox(8);
                body.getStyleClass().add("openui-accordion-body");
                card.getChildren().add(header);

                card.getProperties().put("openui.acc.title", titleLbl);
                card.getProperties().put("openui.acc.chevron", chevron);
                card.getProperties().put("openui.acc.header", header);
                card.getProperties().put("openui.acc.body", body);
                if (i < rootChildren.size()) rootChildren.set(i, card);
                else rootChildren.add(card);
            }

            ComponentSupport.setStyleFlag(card, "openui-accordion-item-last", isLast);
            if (!Objects.equals(titleLbl.getText(), title)) titleLbl.setText(title);

            String iconName = expanded ? "chevron-up" : "chevron-down";
            if (!Objects.equals(chevron.getProperties().get("openui.acc.icon"), iconName)) {
                chevron.getProperties().put("openui.acc.icon", iconName);
                IconGlyphs.updateIcon(chevron, iconName, null, 15);
            }

            ComponentSupport.setStyleFlag(header, "openui-accordion-trigger-open", expanded);
            AccessibilitySupport.setAccessibleText(header, AccessibilitySupport.firstNonBlank(title, val, "Section"));
            AccessibilitySupport.setAccessibleHelp(header, expanded ? "Expanded" : "Collapsed");
            final boolean exp = expanded;
            header.setExpandedSupplier(() -> exp);
            if (!Objects.equals(header.getProperties().get("openui.acc.val"), val)
                    || !Objects.equals(header.getProperties().get("openui.acc.exp"), expanded)) {
                header.getProperties().put("openui.acc.val", val);
                header.getProperties().put("openui.acc.exp", expanded);
                Runnable toggleSection = () -> {
                    state.userInteracted = true;
                    state.openValue = exp ? "" : val;
                    renderItems(state);
                };
                header.setOnMouseClicked(e -> toggleSection.run());
                header.setOnFire(toggleSection);
            }

            if (expanded && state.lastCtx != null) {
                ComponentSupport.reconcileChildren(body.getChildren(), ComponentSupport.uiContent(item.props(), "content"), state.lastCtx);
                if (card.getChildren().size() < 2) card.getChildren().add(body);
            } else {
                if (card.getChildren().size() > 1) card.getChildren().remove(1, card.getChildren().size());
            }
        }
        if (rootChildren.size() > count) {
            rootChildren.remove(count, rootChildren.size());
        }
    }
}
