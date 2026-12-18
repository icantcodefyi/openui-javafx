package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;

import static dev.openuifx.components.layout.LayoutComponents.itemValue;
import static dev.openuifx.components.layout.LayoutComponents.remapSelection;

/** Tabs: a bar of tab buttons over the active {@link TabItemComponent}'s content. */
public final class TabsComponent implements FxComponent {
    private static final class TabsState {
        String activeValue;
        boolean userInteracted;
        boolean streaming;
        VBox root;
        ScrollPane preview;
        Map<String, Integer> prevSizes;
        final FlowPane bar = new FlowPane(4, 4);
        final VBox body = new VBox(10);
        List<UINode> lastItems = List.of();
        RenderContext lastCtx;
    }

    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox root = new VBox(10);
        root.getStyleClass().add("openui-tabs");
        TabsState state = new TabsState();
        state.root = root;
        state.body.addEventHandler(RenderContext.FIELD_EDIT, event -> state.userInteracted = true);
        state.bar.getStyleClass().add("openui-tabs-bar");
        state.bar.setAlignment(Pos.CENTER_LEFT);
        state.bar.setAccessibleRoleDescription("tab list");
        state.body.getStyleClass().add("openui-tab-content");
        state.body.setAccessibleRoleDescription("tab panel");
        root.getChildren().addAll(state.bar, state.body);
        root.getProperties().put("openui.tabs.state", state);
        update(root, node, ctx);
        return root;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox root)) return false;
        Object stObj = root.getProperties().get("openui.tabs.state");
        if (!(stObj instanceof TabsState state)) return false;
        if (ComponentSupport.panelHasFocus(root, "openui-tab-content")) state.userInteracted = true;

        List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
        if (state.userInteracted && state.streaming) {
            state.activeValue = remapSelection(state.lastItems, items, state.activeValue, "tab-");
        }
        state.streaming = ctx.isStreaming();
        state.lastItems = items;
        state.lastCtx = ctx;

        if (items.isEmpty()) {
            releasePreview(state);
            state.bar.getChildren().clear();
            state.body.getChildren().clear();
            return true;
        }

        if (state.activeValue == null || (!state.userInteracted && !ctx.isStreaming())) {
            state.activeValue = itemValue(items, 0, "tab-");
        }

        // Streaming auto-follow: switch to the tab actively receiving new content
        if (!state.userInteracted) {
            Map<String, Integer> nextSizes = new HashMap<>();
            String candidate = null;
            for (int i = 0; i < items.size(); i++) {
                String val = itemValue(items, i, "tab-");
                int size = ComponentSupport.uiChildren(items.get(i).props(), "content").size();
                nextSizes.put(val, size);
                if (state.prevSizes != null && size > state.prevSizes.getOrDefault(val, 0)) {
                    candidate = val;
                }
            }
            if (state.prevSizes != null && ctx.isStreaming() && candidate != null) {
                // Auto-follow is temporary. Keep the measured default panel's
                // footprint, allowing taller previews to scroll until selected.
                if (!candidate.equals(state.activeValue) && state.preview == null && state.body.getHeight() > 0) {
                    double height = state.body.getHeight();
                    state.root.getChildren().remove(state.body);
                    state.preview = new ScrollPane(state.body);
                    state.preview.getStyleClass().add("openui-tab-preview");
                    state.preview.setFitToWidth(true);
                    state.preview.setFocusTraversable(false);
                    state.preview.setMinHeight(height);
                    state.preview.setPrefHeight(height);
                    state.preview.setMaxHeight(height);
                    state.root.getChildren().add(state.preview);
                }
                state.activeValue = candidate;
            }
            state.prevSizes = nextSizes;
        }

        boolean found = IntStream.range(0, items.size())
                .anyMatch(i -> itemValue(items, i, "tab-").equals(state.activeValue));
        if (!found) state.activeValue = itemValue(items, 0, "tab-");

        renderTabs(state);
        ComponentSupport.applyStreamingState(root, ctx);
        return true;
    }

    private void releasePreview(TabsState state) {
        if (state.preview == null) return;
        state.preview.setContent(null);
        state.root.getChildren().set(1, state.body);
        state.preview = null;
    }

    private void renderTabs(TabsState state) {
        if (!state.streaming || state.userInteracted) releasePreview(state);
        int count = state.lastItems.size();
        var barChildren = state.bar.getChildren();
        UINode activeItem = null;

        for (int i = 0; i < count; i++) {
            UINode item = state.lastItems.get(i);
            String val = itemValue(state.lastItems, i, "tab-");
            String label = ComponentSupport.str(item.props(), "trigger", val);
            boolean isActive = val.equals(state.activeValue);
            if (isActive) activeItem = item;

            AccessibilitySupport.AccessibleTabButton btn;
            if (i < barChildren.size() && barChildren.get(i) instanceof AccessibilitySupport.AccessibleTabButton existing) {
                btn = existing;
            } else {
                btn = new AccessibilitySupport.AccessibleTabButton("");
                btn.getStyleClass().add("openui-tab-trigger");
                btn.setMinWidth(Region.USE_PREF_SIZE);
                if (i < barChildren.size()) barChildren.set(i, btn);
                else barChildren.add(btn);
            }

            if (!Objects.equals(btn.getText(), label)) btn.setText(label);
            ComponentSupport.setStyleFlag(btn, "openui-tab-trigger-active", isActive);
            btn.setTabSelected(isActive);
            AccessibilitySupport.setAccessibleText(btn, AccessibilitySupport.firstNonBlank(label, val, "Tab"));

            if (!Objects.equals(btn.getProperties().get("openui.tab.val"), val)
                    || !Objects.equals(btn.getProperties().get("openui.tab.idx"), i)) {
                btn.getProperties().put("openui.tab.val", val);
                btn.getProperties().put("openui.tab.idx", i);
                final int tabIndex = i;
                btn.setOnAction(e -> {
                    state.userInteracted = true;
                    state.activeValue = val;
                    renderTabs(state);
                });
                btn.setOnKeyPressed(e -> {
                    if (e.getCode() == KeyCode.RIGHT || e.getCode() == KeyCode.LEFT) {
                        int n = state.bar.getChildren().size();
                        if (n > 1) {
                            int nextIdx = (tabIndex + (e.getCode() == KeyCode.RIGHT ? 1 : -1) + n) % n;
                            Node target = state.bar.getChildren().get(nextIdx);
                            target.requestFocus();
                            if (target instanceof Button targetBtn) targetBtn.fire();
                            e.consume();
                        }
                    }
                });
            }
        }
        if (barChildren.size() > count) {
            barChildren.remove(count, barChildren.size());
        }

        if (activeItem != null && state.lastCtx != null) {
            List<UINode> content = ComponentSupport.uiContent(activeItem.props(), "content");
            ComponentSupport.reconcileChildren(state.body.getChildren(), content, state.lastCtx);
        } else if (!state.body.getChildren().isEmpty()) {
            state.body.getChildren().clear();
        }
    }
}
