package dev.openuifx.components.layout;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.PendingSlot;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.ViewportVBox;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Separator;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Layout components (10):
 * Stack, Tabs, TabItem, Accordion, AccordionItem, Steps, StepsItem, Carousel, Separator, Modal.
 * Each component lives in its own class in this package. This class registers them and holds the
 * flex-container helpers that Stack, Card and the chat components share.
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

    static boolean updateFlexContainer(Pane pane, UINode node, Props props, RenderContext ctx,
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

        List<UINode> children = ComponentSupport.uiContent(props, "children");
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

    /** Keeps the same Tabs or Accordion item selected, by key, when the item list changes. */
    static String remapSelection(List<UINode> previous, List<UINode> items, String value, String prefix) {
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
}
