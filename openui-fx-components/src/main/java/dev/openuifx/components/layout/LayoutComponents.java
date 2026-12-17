package dev.openuifx.components.layout;

import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.PendingSlot;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.BoundedDialog;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.support.ViewportVBox;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Layout components (10):
 * Stack, Tabs, TabItem, Accordion, AccordionItem, Steps, StepsItem, Carousel, Separator, Modal.
 */
public final class LayoutComponents {

    private LayoutComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Stack", new StackComponent());
        registry.register("Tabs", new TabsComponent());
        registry.register("TabItem", new TabItemComponent());
        registry.register("Accordion", new AccordionComponent());
        registry.register("AccordionItem", new AccordionItemComponent());
        registry.register("Steps", new StepsComponent());
        registry.register("StepsItem", new StepsItemComponent());
        registry.register("Carousel", new CarouselComponent());
        registry.register("Separator", new SeparatorComponent());
        registry.register("Modal", new ModalComponent());
    }

    // ── Flex helper shared by Stack & Card ───────────────────────────────────

    public static Pane createFlexContainer(Props props, String defaultDirection, String defaultGap) {
        String direction = ComponentSupport.str(props, "direction", defaultDirection);
        boolean wrap = ComponentSupport.bool(props, "wrap", false);
        Pane pane;
        if (wrap) {
            FlowPane fp = new FlowPane();
            fp.setOrientation("column".equalsIgnoreCase(direction) ? Orientation.VERTICAL : Orientation.HORIZONTAL);
            pane = fp;
        } else if ("row".equalsIgnoreCase(direction)) {
            pane = new HBox();
        } else {
            pane = new ViewportVBox();
        }
        return pane;
    }

    public static boolean updateFlexContainer(Pane pane, Props props, RenderContext ctx,
                                              String defaultDirection, String defaultGap) {
        return updateFlexContainer(pane, null, props, ctx, defaultDirection, defaultGap);
    }

    /** As above, and while streaming, holds the places of children that still wait on later statements. */
    public static boolean updateFlexContainer(Pane pane, UINode node, RenderContext ctx,
                                              String defaultDirection, String defaultGap) {
        return updateFlexContainer(pane, node, node.props(), ctx, defaultDirection, defaultGap);
    }

    private static boolean updateFlexContainer(Pane pane, UINode node, Props props, RenderContext ctx,
                                               String defaultDirection, String defaultGap) {
        String direction = ComponentSupport.str(props, "direction", defaultDirection).toLowerCase();
        boolean wrap = ComponentSupport.bool(props, "wrap", false);
        // A partially streamed enum can change spelling without changing the pane type.
        if (wrap != (pane instanceof FlowPane) || (!wrap && "row".equals(direction) != (pane instanceof HBox))) {
            // Release ownership before the replacement mounts the same rendered nodes.
            if (pane instanceof ViewportVBox column) column.setLogicalChildren(List.of());
            pane.getChildren().clear();
            return false;
        }

        double gap = ComponentSupport.gapPx(ComponentSupport.str(props, "gap", defaultGap), 12);
        String align = ComponentSupport.str(props, "align", "stretch");
        String justify = ComponentSupport.str(props, "justify", "start");
        boolean isRow = "row".equalsIgnoreCase(direction);
        Pos pos = ComponentSupport.alignmentPos(align, justify, isRow);

        List<UINode> children = ComponentSupport.uiChildren(props, "children");
        List<Node> rendered = new ArrayList<>(children.size());
        for (UINode child : children) {
            Node n = ctx.render(child);
            if (n != null) rendered.add(n);
        }
        if (node != null && pane instanceof ViewportVBox) rendered = holdPendingSlots(pane, node, "children", rendered, ctx);

        if (pane instanceof FlowPane fp) {
            fp.setOrientation("column".equals(direction) ? Orientation.VERTICAL : Orientation.HORIZONTAL);
            fp.setHgap(gap);
            fp.setVgap(gap);
            fp.setAlignment(pos);
            ComponentSupport.reconcileNodes(fp.getChildren(), rendered);
        } else if (pane instanceof HBox hb) {
            hb.setSpacing(gap);
            hb.setAlignment(pos);
            hb.setFillHeight("stretch".equalsIgnoreCase(align));
            applyJustifiedChildren(hb, rendered, justify, true);
        } else if (pane instanceof VBox vb) {
            if (vb.getSpacing() != gap) vb.setSpacing(gap);
            if (vb.getAlignment() != pos) vb.setAlignment(pos);
            boolean fillWidth = "stretch".equalsIgnoreCase(align);
            if (vb.isFillWidth() != fillWidth) vb.setFillWidth(fillWidth);
            applyJustifiedChildren(vb, rendered, justify, false);
        }

        ComponentSupport.applyStreamingState(pane, ctx);
        return true;
    }

    /**
     * Inserts a quiet, non-interactive block for each entry of {@code slot} that still waits on a later
     * statement, where that entry will render, so content arriving later takes the block's place instead of
     * pushing its siblings down. Blocks are reused across frames by the entry they hold and leave when the
     * entry renders or the stream finishes. Resolved content never gets one.
     */
    public static List<Node> holdPendingSlots(Pane pane, UINode node, String slot, List<Node> rendered, RenderContext ctx) {
        @SuppressWarnings("unchecked")
        var held = (Map<String, Region>) pane.getProperties().get("openui.pending");
        List<PendingSlot> pending = ctx.pendingSlots(node, slot);
        if (pending.isEmpty()) {
            if (held != null) pane.getProperties().remove("openui.pending");
            return rendered;
        }
        var next = new HashMap<String, Region>();
        var out = new ArrayList<Node>(rendered.size() + pending.size());
        int at = 0;
        for (PendingSlot entry : pending) {
            while (at < entry.index() && at < rendered.size()) out.add(rendered.get(at++));
            String id = entry.id() == null ? "#" + out.size() : entry.id();
            Region block = held == null ? null : held.get(id);
            if (block == null) block = placeholder();
            block.setPrefHeight(estimatedHeight(entry.type(), entry.items()));
            next.put(id, block);
            out.add(block);
        }
        while (at < rendered.size()) out.add(rendered.get(at++));
        pane.getProperties().put("openui.pending", next);
        return out;
    }

    private static Region placeholder() {
        Region block = new Region();
        block.getStyleClass().add("openui-pending-slot");
        block.setFocusTraversable(false);
        block.setMouseTransparent(true);
        block.setMinHeight(Region.USE_PREF_SIZE);
        block.setMaxHeight(Region.USE_PREF_SIZE);
        block.setMaxWidth(Double.MAX_VALUE);
        AccessibilitySupport.markDecorative(block);
        return block;
    }

    /**
     * Typical rendered height of a component, so its arrival moves later siblings as little as possible.
     * A form grows by one labelled field per entry in its field list, above its action row.
     */
    static double estimatedHeight(String type, int items) {
        if (type == null) return 40;
        if (type.endsWith("Chart")) return 260;
        return switch (type) {
            case "Form" -> 40 + 66 * Math.max(1, items);
            case "Table" -> 160;
            case "Image", "ImageBlock", "ImageGallery", "Carousel" -> 200;
            case "Tabs", "Accordion", "Steps" -> 140;
            case "Card", "Stack", "TextCallout", "Callout" -> 80;
            case "CardHeader", "Buttons", "Button", "FormControl", "Input", "Select", "TextArea" -> 40;
            default -> 24;
        };
    }

    private static void applyJustifiedChildren(Pane box, List<Node> rendered, String justify, boolean isRow) {
        String j = justify == null ? "start" : justify.toLowerCase();
        boolean spaced = "between".equals(j) || "around".equals(j) || "evenly".equals(j);
        if (!spaced || rendered.size() <= 1) {
            if (isRow) {
                for (Node n : rendered) {
                    if (n.getStyleClass().contains("openui-card")
                            || n.getStyleClass().contains("openui-form-control")
                            || n.getStyleClass().contains("openui-chart-container")
                            || n.getStyleClass().contains("openui-table-wrapper")
                            || n.getStyleClass().contains("openui-choice-group")) {
                        HBox.setHgrow(n, Priority.ALWAYS);
                        if (n instanceof Region r) r.setMaxWidth(Double.MAX_VALUE);
                    }
                }
            }
            if (box instanceof ViewportVBox vvb) {
                vvb.setAllowVirtualize("start".equals(j) || j.isEmpty());
                vvb.setLogicalChildren(rendered);
            } else {
                ComponentSupport.reconcileNodes(box.getChildren(), rendered);
            }
            return;
        }

        // Spacers are pooled on the box so a streamed frame does not replace them all.
        @SuppressWarnings("unchecked")
        List<Region> pool = (List<Region>) box.getProperties().computeIfAbsent("openui.spacers", k -> new ArrayList<Region>());
        int[] used = {0};
        java.util.function.Supplier<Region> spacer = () -> {
            if (used[0] == pool.size()) pool.add(makeSpacer(isRow));
            return pool.get(used[0]++);
        };
        List<Node> withSpacers = new ArrayList<>();
        if ("around".equals(j) || "evenly".equals(j)) {
            withSpacers.add(spacer.get());
        }
        for (int i = 0; i < rendered.size(); i++) {
            withSpacers.add(rendered.get(i));
            if (i < rendered.size() - 1) {
                withSpacers.add(spacer.get());
            }
        }
        if ("around".equals(j) || "evenly".equals(j)) {
            withSpacers.add(spacer.get());
        }
        if (box instanceof ViewportVBox vvb) {
            vvb.setAllowVirtualize(false);
            vvb.setLogicalChildren(withSpacers);
        } else {
            ComponentSupport.reconcileNodes(box.getChildren(), withSpacers);
        }
    }

    private static Region makeSpacer(boolean horizontal) {
        Region r = new Region();
        AccessibilitySupport.markDecorative(r);
        if (horizontal) HBox.setHgrow(r, Priority.ALWAYS);
        else VBox.setVgrow(r, Priority.ALWAYS);
        return r;
    }

    // ── 1. Stack ─────────────────────────────────────────────────────────────

    public static final class StackComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            Pane pane = createFlexContainer(node.props(), "column", "m");
            pane.getStyleClass().add("openui-stack");
            updateFlexContainer(pane, node, ctx, "column", "m");
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Pane pane)) return false;
            return updateFlexContainer(pane, node, ctx, "column", "m");
        }
    }

    // ── 2. Tabs & 3. TabItem ─────────────────────────────────────────────────

    private static String remapSelection(List<UINode> previous, List<UINode> items, String value, String prefix) {
        for (int i = 0; i < previous.size(); i++) {
            UINode selected = previous.get(i);
            if (!ComponentSupport.str(selected.props(), "value", prefix + i).equals(value)) continue;
            for (int j = 0; j < items.size(); j++) {
                if (items.get(j).key().equals(selected.key())) {
                    return ComponentSupport.str(items.get(j).props(), "value", prefix + j);
                }
            }
            break;
        }
        return value;
    }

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

    public static final class TabsComponent implements FxComponent {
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
                state.activeValue = ComponentSupport.str(items.get(0).props(), "value", "tab-0");
            }

            // Streaming auto-follow: switch to the tab actively receiving new content
            if (!state.userInteracted) {
                Map<String, Integer> nextSizes = new HashMap<>();
                String candidate = null;
                for (int i = 0; i < items.size(); i++) {
                    UINode item = items.get(i);
                    String val = ComponentSupport.str(item.props(), "value", "tab-" + i);
                    int size = ComponentSupport.uiChildren(item.props(), "content").size();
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

            // Ensure activeValue still exists
            boolean found = false;
            for (int i = 0; i < items.size(); i++) {
                String val = ComponentSupport.str(items.get(i).props(), "value", "tab-" + i);
                if (val.equals(state.activeValue)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                state.activeValue = ComponentSupport.str(items.get(0).props(), "value", "tab-0");
            }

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
                String val = ComponentSupport.str(item.props(), "value", "tab-" + i);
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

                String upper = label.toUpperCase(Locale.ROOT);
                if (!Objects.equals(btn.getText(), upper)) btn.setText(upper);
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
                List<UINode> content = ComponentSupport.uiChildren(activeItem.props(), "content");
                ComponentSupport.reconcileChildren(state.body.getChildren(), content, state.lastCtx);
            } else if (!state.body.getChildren().isEmpty()) {
                state.body.getChildren().clear();
            }
        }
    }

    public static final class TabItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            box.setAccessibleRole(AccessibleRole.TAB_ITEM);
            String trigger = ComponentSupport.str(node.props(), "trigger", ComponentSupport.str(node.props(), "value", ""));
            AccessibilitySupport.setAccessibleText(box, trigger);
            ComponentSupport.reconcileChildren(box.getChildren(), ComponentSupport.uiChildren(node.props(), "content"), ctx);
            return true;
        }
    }

    // ── 4. Accordion & 5. AccordionItem ──────────────────────────────────────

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

    public static final class AccordionComponent implements FxComponent {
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
                    state.openValue = ComponentSupport.str(items.get(state.autoOpenIndex).props(), "value", "acc-" + state.autoOpenIndex);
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
                String val = ComponentSupport.str(item.props(), "value", "acc-" + i);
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
                    ComponentSupport.reconcileChildren(body.getChildren(), ComponentSupport.uiChildren(item.props(), "content"), state.lastCtx);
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

    public static final class AccordionItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String trigger = ComponentSupport.str(node.props(), "trigger", ComponentSupport.str(node.props(), "value", ""));
            AccessibilitySupport.setAccessibleText(box, trigger);
            ComponentSupport.reconcileChildren(box.getChildren(), ComponentSupport.uiChildren(node.props(), "content"), ctx);
            return true;
        }
    }

    // ── 6. Steps & 7. StepsItem ──────────────────────────────────────────────

    public static final class StepsComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(0);
            box.getStyleClass().add("openui-steps");
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            int count = items.size();
            var children = box.getChildren();
            for (int i = 0; i < count; i++) {
                UINode item = items.get(i);
                boolean isLast = (i == count - 1);
                String title = ComponentSupport.str(item.props(), "title", "Step " + (i + 1));
                Object rawDetails = item.props().raw("details");

                HBox row;
                Label badge;
                Region connector;
                Label titleLbl;
                VBox content;
                VBox mdBox;
                if (i < children.size() && children.get(i) instanceof HBox existingRow
                        && existingRow.getProperties().get("openui.step.title") instanceof Label existingTitle) {
                    row = existingRow;
                    badge = (Label) row.getProperties().get("openui.step.badge");
                    connector = (Region) row.getProperties().get("openui.step.connector");
                    titleLbl = existingTitle;
                    content = (VBox) row.getProperties().get("openui.step.content");
                    mdBox = (VBox) row.getProperties().get("openui.step.md");
                } else {
                    badge = new Label(String.format("%02d", i + 1));
                    badge.getStyleClass().add("openui-step-badge");
                    badge.setFocusTraversable(false);
                    badge.setAccessibleText("");

                    connector = new Region();
                    connector.getStyleClass().add("openui-step-connector");
                    AccessibilitySupport.markDecorative(connector);
                    VBox.setVgrow(connector, Priority.ALWAYS);

                    VBox gutter = new VBox(0, badge, connector);
                    gutter.setAlignment(Pos.TOP_CENTER);

                    titleLbl = new Label();
                    titleLbl.getStyleClass().add("openui-step-title");
                    titleLbl.setWrapText(true);

                    mdBox = MarkdownBuilder.create("", ctx);
                    content = new VBox(4, titleLbl);
                    content.getStyleClass().add("openui-step-details");
                    HBox.setHgrow(content, Priority.ALWAYS);

                    row = new HBox(12, gutter, content);
                    row.setAccessibleRole(AccessibleRole.LIST_ITEM);
                    row.getProperties().put("openui.step.badge", badge);
                    row.getProperties().put("openui.step.connector", connector);
                    row.getProperties().put("openui.step.title", titleLbl);
                    row.getProperties().put("openui.step.content", content);
                    row.getProperties().put("openui.step.md", mdBox);
                    if (i < children.size()) children.set(i, row);
                    else children.add(row);
                }

                String badgeText = String.format("%02d", i + 1);
                if (!Objects.equals(badge.getText(), badgeText)) badge.setText(badgeText);
                boolean showConnector = !isLast;
                if (connector.isVisible() != showConnector) connector.setVisible(showConnector);
                if (connector.isManaged() != showConnector) connector.setManaged(showConnector);

                if (!Objects.equals(titleLbl.getText(), title)) {
                    titleLbl.setText(title);
                    AccessibilitySupport.markHeading(titleLbl, "Step " + (i + 1) + ": " + title, 0);
                }

                if (rawDetails instanceof UINode detailNode) {
                    Node rendered = ctx.render(detailNode);
                    ComponentSupport.reconcileNodes(content.getChildren(),
                            rendered != null ? List.of(titleLbl, rendered) : List.of(titleLbl));
                } else if (rawDetails != null) {
                    MarkdownBuilder.update(mdBox, String.valueOf(rawDetails), ctx);
                    ComponentSupport.reconcileNodes(content.getChildren(), List.of(titleLbl, mdBox));
                } else {
                    ComponentSupport.reconcileNodes(content.getChildren(), List.of(titleLbl));
                }
            }
            if (children.size() > count) {
                children.remove(count, children.size());
            }
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }
    }

    public static final class StepsItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(4);
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String title = ComponentSupport.str(node.props(), "title");
            Label t = new Label(title);
            t.getStyleClass().add("openui-step-title");
            AccessibilitySupport.markHeading(t, title, 0);
            VBox d = MarkdownBuilder.create(ComponentSupport.str(node.props(), "details"), ctx);
            box.getChildren().setAll(t, d);
            return true;
        }
    }

    // ── 8. Carousel ──────────────────────────────────────────────────────────

    public static final class CarouselComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox wrapper = new VBox(8);
            wrapper.getStyleClass().add("openui-carousel");

            HBox track = new HBox(12);
            track.setPadding(new Insets(2, 2, 6, 2));

            ScrollPane scroller = new ScrollPane(track);
            scroller.getStyleClass().add("openui-carousel-scroll");
            // Reserve the bar's height: an AS_NEEDED bar is left out of the preferred height and
            // clips the slides when it appears. A bar with nothing to scroll is disabled and hidden.
            scroller.setHbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
            scroller.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            scroller.setFitToHeight(true);
            scroller.setPannable(true);
            scroller.setAccessibleText("Carousel");

            Button prev = new Button();
            prev.getStyleClass().add("openui-carousel-nav-btn");
            Node prevIcon = IconGlyphs.createIcon("chevron-left", null, 15);
            AccessibilitySupport.markDecorative(prevIcon);
            prev.setGraphic(prevIcon);
            prev.setAccessibleText("Previous slide");
            prev.setOnAction(e -> scroller.setHvalue(Math.max(0.0, scroller.getHvalue() - 0.35)));

            Button next = new Button();
            next.getStyleClass().add("openui-carousel-nav-btn");
            Node nextIcon = IconGlyphs.createIcon("chevron-right", null, 15);
            AccessibilitySupport.markDecorative(nextIcon);
            next.setGraphic(nextIcon);
            next.setAccessibleText("Next slide");
            next.setOnAction(e -> scroller.setHvalue(Math.min(1.0, scroller.getHvalue() + 0.35)));

            HBox controls = new HBox(6, prev, next);
            controls.setAlignment(Pos.CENTER_RIGHT);

            scroller.viewportBoundsProperty().addListener((obs, o, bounds) ->
                    fitCarouselSlides(track, bounds.getWidth(), controls));

            wrapper.getChildren().addAll(scroller, controls);
            wrapper.getProperties().put("openui.carousel.track", track);
            wrapper.getProperties().put("openui.carousel.scroller", scroller);
            wrapper.getProperties().put("openui.carousel.controls", controls);
            update(wrapper, node, ctx);
            return wrapper;
        }

        private static void fitCarouselSlides(HBox track, double viewportWidth, HBox controls) {
            int count = track.getChildren().size();
            if (count == 0 || viewportWidth <= 40) return;
            double spacing = track.getSpacing();
            double insets = track.getPadding().getLeft() + track.getPadding().getRight();
            double avail = viewportWidth - insets;
            double perSlide = (avail - (count - 1) * spacing) / count;
            boolean fitsAll = count <= 3 && perSlide >= 220;
            for (Node n : track.getChildren()) {
                if (n instanceof Region r) {
                    r.setPrefWidth(fitsAll ? Math.floor(perSlide) : 300);
                }
            }
            boolean showNav = !fitsAll && count > 1;
            controls.setVisible(showNav);
            controls.setManaged(showNav);
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox wrapper)) return false;
            if (!(wrapper.getProperties().get("openui.carousel.track") instanceof HBox track)) return false;

            String variant = ComponentSupport.str(node.props(), "variant", "card");
            List<Object> rawSlides = node.props().list("children");
            @SuppressWarnings("unchecked")
            List<VBox> pool = (List<VBox>) wrapper.getProperties().computeIfAbsent("openui.carousel.slides", k -> new ArrayList<VBox>());
            while (pool.size() > rawSlides.size()) pool.remove(pool.size() - 1);
            List<Node> slides = new ArrayList<>(rawSlides.size());

            for (int idx = 0; idx < rawSlides.size(); idx++) {
                Object slideObj = rawSlides.get(idx);
                if (idx == pool.size()) {
                    VBox fresh = new VBox(8);
                    fresh.getStyleClass().add("openui-carousel-slide");
                    pool.add(fresh);
                }
                VBox slideBox = pool.get(idx);
                ComponentSupport.setVariantClass(slideBox, "openui-carousel-slide-", variant, "card", "sunk");
                slideBox.setAccessibleRoleDescription("slide " + (idx + 1) + " of " + rawSlides.size());

                List<Node> content = new ArrayList<>();
                if (slideObj instanceof List<?> list) {
                    for (Object item : list) {
                        if (item instanceof UINode child) {
                            Node rendered = ctx.render(child);
                            if (rendered != null) content.add(rendered);
                        }
                    }
                } else if (slideObj instanceof UINode singleChild) {
                    Node rendered = ctx.render(singleChild);
                    if (rendered != null) content.add(rendered);
                }
                ComponentSupport.reconcileNodes(slideBox.getChildren(), content);
                slides.add(slideBox);
            }

            ComponentSupport.reconcileNodes(track.getChildren(), slides);
            if (wrapper.getProperties().get("openui.carousel.scroller") instanceof ScrollPane sp) {
                AccessibilitySupport.setAccessibleText(sp, slides.isEmpty()
                        ? "Carousel"
                        : "Carousel, " + slides.size() + (slides.size() == 1 ? " slide" : " slides"));
                if (wrapper.getProperties().get("openui.carousel.controls") instanceof HBox controls) {
                    fitCarouselSlides(track, sp.getViewportBounds().getWidth(), controls);
                }
            }
            return true;
        }
    }

    // ── 9. Separator ─────────────────────────────────────────────────────────

    public static final class SeparatorComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            Separator sep = new Separator();
            sep.getStyleClass().add("openui-separator");
            update(sep, node, ctx);
            return sep;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Separator sep)) return false;
            String orient = ComponentSupport.str(node.props(), "orientation", "horizontal");
            boolean vertical = "vertical".equalsIgnoreCase(orient);
            sep.setOrientation(vertical ? Orientation.VERTICAL : Orientation.HORIZONTAL);
            boolean decorative = ComponentSupport.bool(node.props(), "decorative", true);
            if (decorative) {
                AccessibilitySupport.markDecorative(sep);
            } else {
                sep.setFocusTraversable(false);
                sep.setAccessibleRoleDescription("separator");
                AccessibilitySupport.setAccessibleText(sep, vertical ? "Vertical separator" : "Horizontal separator");
            }
            return true;
        }
    }

    // ── 10. Modal ────────────────────────────────────────────────────────────

    private static final class ModalState {
        Stage dialogStage;
        StackPane dialogWrapper;
        final VBox sheet = new VBox(14);
        final Label titleLbl = new Label();
        final VBox contentBox = new VBox(12);
        final ScrollPane scroller = BoundedDialog.scroller(contentBox);
        Binding openBinding;
        RenderContext lastCtx;
        String lastTitle = "";
        boolean showing;
        boolean dismissedLiteral;
        ChangeListener<Window> windowListener;
    }

    public static final class ModalComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            StackPane anchor = new StackPane();
            anchor.getStyleClass().add("openui-modal-anchor");
            anchor.setManaged(false);
            anchor.setVisible(false);

            ModalState state = new ModalState();
            state.sheet.getStyleClass().add("openui-modal-sheet");
            state.sheet.setAccessibleRole(AccessibleRole.DIALOG);
            state.titleLbl.getStyleClass().add("openui-modal-title");
            HBox.setHgrow(state.titleLbl, Priority.ALWAYS);

            Button closeBtn = new Button();
            closeBtn.getStyleClass().addAll("openui-btn", "openui-btn-tertiary", "openui-icon-btn");
            Node closeIcon = IconGlyphs.createIcon("x", null, 16);
            AccessibilitySupport.markDecorative(closeIcon);
            closeBtn.setGraphic(closeIcon);
            closeBtn.setAccessibleText("Close dialog");
            closeBtn.setOnAction(e -> closeModal(anchor, state));

            HBox header = new HBox(8, state.titleLbl, closeBtn);
            header.setAlignment(Pos.CENTER_LEFT);
            Separator sep = new Separator();
            AccessibilitySupport.markDecorative(sep);
            state.sheet.getChildren().addAll(header, sep, state.scroller);
            // Content can also grow between renders, e.g. a tab switch or a loaded image.
            state.contentBox.layoutBoundsProperty().addListener((obs, old, bounds) -> {
                if (state.dialogStage != null && bounds.getHeight() > old.getHeight()) {
                    BoundedDialog.fit(state.dialogStage, false);
                }
            });

            state.windowListener = (obs, oldWin, newWin) -> onWindowChanged(anchor, state, newWin);
            anchor.sceneProperty().addListener((obs, oldScene, newScene) -> onSceneChanged(anchor, state, oldScene, newScene));

            anchor.getProperties().put("openui.modal.state", state);
            update(anchor, node, ctx);
            return anchor;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof StackPane anchor)) return false;
            if (!(anchor.getProperties().get("openui.modal.state") instanceof ModalState state)) return false;

            state.lastCtx = ctx;
            state.openBinding = node.props().binding("open");
            String title = ComponentSupport.str(node.props(), "title", "");
            state.lastTitle = title;
            state.titleLbl.setText(title);
            AccessibilitySupport.markHeading(state.titleLbl, title, 0);
            AccessibilitySupport.setAccessibleText(state.sheet, AccessibilitySupport.firstNonBlank(title, "Dialog"));

            String size = ComponentSupport.str(node.props(), "size", "md");
            double prefWidth = switch (size.toLowerCase()) {
                case "sm" -> 380;
                case "lg" -> 700;
                default -> 520;
            };
            state.sheet.setPrefWidth(prefWidth);

            ComponentSupport.reconcileChildren(
                    state.contentBox.getChildren(),
                    ComponentSupport.uiChildren(node.props(), "children"),
                    ctx
            );

            syncModalThemeAndStyles(anchor, state, ctx);

            Object openVal = state.openBinding != null ? ctx.read(state.openBinding) : node.props().raw("open");
            boolean shouldOpen = ComponentSupport.isTruthy(openVal);

            if (!shouldOpen || state.openBinding != null) state.dismissedLiteral = false;

            if (shouldOpen && !state.dismissedLiteral) {
                if (state.dialogStage != null && state.dialogStage.getModality() != modality(ctx)) {
                    replaceStage(anchor, state, ctx);
                }
                if (!state.showing || (hasWindow(anchor) && (state.dialogStage == null || !state.dialogStage.isShowing()))) {
                    openModal(anchor, state, title, ctx);
                } else if (state.dialogStage != null) {
                    state.dialogStage.setTitle(title);
                    BoundedDialog.fit(state.dialogStage, false);
                }
            } else if (state.showing
                    || (state.dialogStage != null && state.dialogStage.isShowing())
                    || !anchor.getChildren().isEmpty()) {
                hideModal(anchor, state);
            }
            return true;
        }

        private static boolean hasWindow(StackPane anchor) {
            Scene scene = anchor.getScene();
            return scene != null && scene.getWindow() != null;
        }

        private void onSceneChanged(StackPane anchor, ModalState state, Scene oldScene, Scene newScene) {
            if (oldScene != null) {
                oldScene.windowProperty().removeListener(state.windowListener);
            }
            if (newScene == null) {
                disposeDialogStage(state);
                return;
            }
            newScene.windowProperty().addListener(state.windowListener);
            onWindowChanged(anchor, state, newScene.getWindow());
        }

        private void onWindowChanged(StackPane anchor, ModalState state, Window newWindow) {
            if (newWindow == null) {
                disposeDialogStage(state);
                return;
            }
            if (state.showing) {
                openModal(anchor, state, state.lastTitle, state.lastCtx);
            }
        }

        private void syncModalThemeAndStyles(StackPane anchor, ModalState state, RenderContext ctx) {
            if (state.dialogWrapper != null) {
                BoundedDialog.applyTheme(state.dialogWrapper, ctx);
            }
            if (state.dialogStage != null && state.dialogStage.getScene() != null && anchor.getScene() != null) {
                List<String> sheets = ComponentSupport.collectStylesheets(anchor);
                var modalSheets = state.dialogStage.getScene().getStylesheets();
                if (!modalSheets.equals(sheets)) {
                    modalSheets.setAll(sheets);
                }
            }
        }

        private static Modality modality(RenderContext ctx) {
            return ctx.isStreaming() ? Modality.NONE : Modality.WINDOW_MODAL;
        }

        private Stage createStage(StackPane anchor, ModalState state, Window owner, RenderContext ctx) {
            Stage stage = new Stage();
            stage.initOwner(owner);
            stage.initModality(modality(ctx));
            stage.setOnCloseRequest(e -> closeModal(anchor, state));
            return stage;
        }

        // Modality is immutable after first show. Transfer the whole scene so skins,
        // listeners and user edits survive both stream completion and later reopens.
        private void replaceStage(StackPane anchor, ModalState state, RenderContext ctx) {
            Stage old = state.dialogStage;
            Scene scene = old.getScene();
            Node focus = scene.getFocusOwner();
            TextInputControl input = focus instanceof TextInputControl field ? field : null;
            int start = input == null ? 0 : input.getAnchor();
            int end = input == null ? 0 : input.getCaretPosition();
            double scroll = state.scroller.getVvalue();
            boolean showing = old.isShowing();
            Stage next = createStage(anchor, state, old.getOwner(), ctx);
            next.setTitle(state.lastTitle);
            next.setX(old.getX());
            next.setY(old.getY());
            next.setWidth(old.getWidth());
            next.setHeight(old.getHeight());
            old.hide();
            old.setScene(null);
            state.dialogStage = next;
            next.setScene(scene);
            if (showing) {
                next.show();
                if (focus != null) focus.requestFocus();
                if (input != null) input.selectRange(start, end);
                state.scroller.setVvalue(scroll);
            }
        }

        private void openModal(StackPane anchor, ModalState state, String title, RenderContext ctx) {
            state.showing = true;
            state.lastTitle = title;
            Scene ownerScene = anchor.getScene();
            Window ownerWindow = ownerScene != null ? ownerScene.getWindow() : null;
            if (ownerScene == null || ownerWindow == null) {
                // Truly headless / not yet attached to a window: render inline inside anchor until a window appears
                if (state.dialogStage != null && state.dialogStage.isShowing()) {
                    state.dialogStage.hide();
                }
                if (state.dialogWrapper != null) {
                    state.dialogWrapper.getChildren().remove(state.sheet);
                }
                if (!anchor.getChildren().contains(state.sheet)) {
                    anchor.getChildren().setAll(state.sheet);
                }
                anchor.setManaged(true);
                anchor.setVisible(true);
                return;
            }
            anchor.setManaged(false);
            anchor.setVisible(false);
            anchor.getChildren().clear();

            if (state.dialogStage != null && state.dialogStage.getOwner() != ownerWindow) {
                disposeDialogStage(state);
            }
            if (state.dialogStage == null) {
                Stage stage = createStage(anchor, state, ownerWindow, ctx);
                StackPane wrapper = new StackPane(state.sheet);
                wrapper.getStyleClass().addAll("openui-fx", "openui-root");
                wrapper.setPadding(new Insets(16));

                Scene modalScene = new Scene(wrapper);
                modalScene.setOnKeyPressed(ke -> {
                    if (ke.getCode() == KeyCode.ESCAPE) {
                        closeModal(anchor, state);
                    }
                });
                stage.setScene(modalScene);
                BoundedDialog.revealFocus(modalScene, state.scroller);
                state.dialogStage = stage;
                state.dialogWrapper = wrapper;
            } else if (state.dialogWrapper != null && !state.dialogWrapper.getChildren().contains(state.sheet)) {
                state.dialogWrapper.getChildren().setAll(state.sheet);
            }
            syncModalThemeAndStyles(anchor, state, ctx);
            state.dialogStage.setTitle(title);
            if (!state.dialogStage.isShowing()) {
                state.scroller.setVvalue(0);
                state.dialogStage.show();
                BoundedDialog.fit(state.dialogStage, true);
            }
        }

        private void disposeDialogStage(ModalState state) {
            if (state.dialogStage != null) {
                if (state.dialogStage.isShowing()) {
                    state.dialogStage.close();
                }
                state.dialogStage = null;
            }
            if (state.dialogWrapper != null) {
                state.dialogWrapper.getChildren().clear();
                state.dialogWrapper = null;
            }
        }

        private void hideModal(StackPane anchor, ModalState state) {
            state.showing = false;
            if (state.dialogStage != null && state.dialogStage.isShowing()) {
                state.dialogStage.hide();
            }
            if (anchor != null) {
                anchor.getChildren().clear();
                anchor.setManaged(false);
                anchor.setVisible(false);
            }
        }

        private void closeModal(StackPane anchor, ModalState state) {
            state.dismissedLiteral = state.openBinding == null;
            hideModal(anchor, state);
            if (state.openBinding != null && state.lastCtx != null) {
                state.lastCtx.write(state.openBinding, false);
            }
        }
    }
}
