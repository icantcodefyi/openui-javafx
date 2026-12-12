package dev.openuifx.components.layout;

import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.MarkdownBuilder;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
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
            pane = new VBox();
        }
        pane.getProperties().put("openui.flex.dir", direction.toLowerCase());
        pane.getProperties().put("openui.flex.wrap", wrap);
        return pane;
    }

    public static boolean updateFlexContainer(Pane pane, Props props, RenderContext ctx,
                                              String defaultDirection, String defaultGap) {
        String direction = ComponentSupport.str(props, "direction", defaultDirection).toLowerCase();
        boolean wrap = ComponentSupport.bool(props, "wrap", false);
        if (!Objects.equals(pane.getProperties().get("openui.flex.dir"), direction)
                || !Objects.equals(pane.getProperties().get("openui.flex.wrap"), wrap)) {
            return false; // orientation/wrap mode changed -> recreate cleanly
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

        if (pane instanceof FlowPane fp) {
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
            vb.setSpacing(gap);
            vb.setAlignment(pos);
            vb.setFillWidth("stretch".equalsIgnoreCase(align));
            applyJustifiedChildren(vb, rendered, justify, false);
        }

        ComponentSupport.applyStreamingState(pane, ctx);
        return true;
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
            ComponentSupport.reconcileNodes(box.getChildren(), rendered);
            return;
        }

        List<Node> withSpacers = new ArrayList<>();
        if ("around".equals(j) || "evenly".equals(j)) {
            withSpacers.add(makeSpacer(isRow));
        }
        for (int i = 0; i < rendered.size(); i++) {
            withSpacers.add(rendered.get(i));
            if (i < rendered.size() - 1) {
                withSpacers.add(makeSpacer(isRow));
            }
        }
        if ("around".equals(j) || "evenly".equals(j)) {
            withSpacers.add(makeSpacer(isRow));
        }
        box.getChildren().setAll(withSpacers);
    }

    private static Region makeSpacer(boolean horizontal) {
        Region r = new Region();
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
            updateFlexContainer(pane, node.props(), ctx, "column", "m");
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Pane pane)) return false;
            return updateFlexContainer(pane, node.props(), ctx, "column", "m");
        }
    }

    // ── 2. Tabs & 3. TabItem ─────────────────────────────────────────────────

    private static final class TabsState {
        String activeValue;
        boolean userInteracted;
        Map<String, Integer> prevSizes;
        final HBox bar = new HBox(4);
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
            state.bar.getStyleClass().add("openui-tabs-bar");
            state.bar.setAlignment(Pos.CENTER_LEFT);
            state.body.getStyleClass().add("openui-tab-content");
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

            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            state.lastItems = items;
            state.lastCtx = ctx;

            if (items.isEmpty()) {
                state.bar.getChildren().clear();
                state.body.getChildren().clear();
                return true;
            }

            if (state.activeValue == null) {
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

        private void renderTabs(TabsState state) {
            List<Node> triggers = new ArrayList<>(state.lastItems.size());
            UINode activeItem = null;

            for (int i = 0; i < state.lastItems.size(); i++) {
                UINode item = state.lastItems.get(i);
                String val = ComponentSupport.str(item.props(), "value", "tab-" + i);
                String label = ComponentSupport.str(item.props(), "trigger", val);
                boolean isActive = val.equals(state.activeValue);
                if (isActive) activeItem = item;

                Button btn = new Button(label.toUpperCase(Locale.ROOT));
                btn.getStyleClass().add("openui-tab-trigger");
                btn.setMinWidth(Region.USE_PREF_SIZE);
                if (isActive) btn.getStyleClass().add("openui-tab-trigger-active");
                btn.setOnAction(e -> {
                    state.userInteracted = true;
                    state.activeValue = val;
                    renderTabs(state);
                });
                triggers.add(btn);
            }

            state.bar.getChildren().setAll(triggers);

            if (activeItem != null && state.lastCtx != null) {
                List<UINode> content = ComponentSupport.uiChildren(activeItem.props(), "content");
                ComponentSupport.reconcileChildren(state.body.getChildren(), content, state.lastCtx);
            } else {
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
            ComponentSupport.reconcileChildren(box.getChildren(), ComponentSupport.uiChildren(node.props(), "content"), ctx);
            return true;
        }
    }

    // ── 4. Accordion & 5. AccordionItem ──────────────────────────────────────

    private static final class AccordionState {
        String openValue;
        boolean userInteracted;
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
            root.getProperties().put("openui.accordion.state", new AccordionState(root));
            update(root, node, ctx);
            return root;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox root)) return false;
            Object stObj = root.getProperties().get("openui.accordion.state");
            if (!(stObj instanceof AccordionState state)) return false;

            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");
            state.lastItems = items;
            state.lastCtx = ctx;

            if (!state.userInteracted) {
                if (state.prevItemCount < 0) {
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
            List<Node> sections = new ArrayList<>(state.lastItems.size());
            for (int i = 0; i < state.lastItems.size(); i++) {
                UINode item = state.lastItems.get(i);
                String val = ComponentSupport.str(item.props(), "value", "acc-" + i);
                String title = ComponentSupport.str(item.props(), "trigger", val);
                boolean expanded = val.equals(state.openValue);

                VBox card = new VBox();
                card.getStyleClass().add("openui-accordion-item");
                if (i == state.lastItems.size() - 1) {
                    card.getStyleClass().add("openui-accordion-item-last");
                }

                Label titleLbl = new Label(title);
                titleLbl.getStyleClass().add("openui-accordion-title");
                titleLbl.setWrapText(true);
                titleLbl.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(titleLbl, Priority.ALWAYS);

                Node chevron = IconGlyphs.createIcon(expanded ? "chevron-up" : "chevron-down", null, 15);
                HBox header = new HBox(12, titleLbl, chevron);
                header.getStyleClass().add("openui-accordion-trigger");
                if (expanded) header.getStyleClass().add("openui-accordion-trigger-open");
                header.setAlignment(Pos.CENTER_LEFT);
                header.setFocusTraversable(true);
                header.setOnMouseClicked(e -> {
                    state.userInteracted = true;
                    state.openValue = expanded ? "" : val;
                    renderItems(state);
                });
                header.setOnKeyPressed(e -> {
                    if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) {
                        state.userInteracted = true;
                        state.openValue = expanded ? "" : val;
                        renderItems(state);
                        e.consume();
                    }
                });

                card.getChildren().add(header);
                if (expanded && state.lastCtx != null) {
                    VBox body = new VBox(8);
                    body.getStyleClass().add("openui-accordion-body");
                    ComponentSupport.reconcileChildren(body.getChildren(), ComponentSupport.uiChildren(item.props(), "content"), state.lastCtx);
                    card.getChildren().add(body);
                }
                sections.add(card);
            }
            state.root.getChildren().setAll(sections);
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
            List<Node> rows = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                UINode item = items.get(i);
                boolean isLast = (i == items.size() - 1);
                String title = ComponentSupport.str(item.props(), "title", "Step " + (i + 1));
                Object rawDetails = item.props().raw("details");

                Label badge = new Label(String.format("%02d", i + 1));
                badge.getStyleClass().add("openui-step-badge");

                VBox gutter = new VBox(0, badge);
                gutter.setAlignment(Pos.TOP_CENTER);
                if (!isLast) {
                    Region connector = new Region();
                    connector.getStyleClass().add("openui-step-connector");
                    VBox.setVgrow(connector, Priority.ALWAYS);
                    gutter.getChildren().add(connector);
                }

                Label titleLbl = new Label(title);
                titleLbl.getStyleClass().add("openui-step-title");
                titleLbl.setWrapText(true);

                VBox content = new VBox(4, titleLbl);
                content.getStyleClass().add("openui-step-details");
                HBox.setHgrow(content, Priority.ALWAYS);
                if (rawDetails instanceof UINode detailNode) {
                    Node rendered = ctx.render(detailNode);
                    if (rendered != null) content.getChildren().add(rendered);
                } else if (rawDetails != null) {
                    content.getChildren().add(MarkdownBuilder.create(String.valueOf(rawDetails)));
                }

                HBox row = new HBox(12, gutter, content);
                rows.add(row);
            }
            box.getChildren().setAll(rows);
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
            Label t = new Label(ComponentSupport.str(node.props(), "title"));
            t.getStyleClass().add("openui-step-title");
            VBox d = MarkdownBuilder.create(ComponentSupport.str(node.props(), "details"));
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
            scroller.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
            scroller.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            scroller.setFitToHeight(true);
            scroller.setPannable(true);

            Button prev = new Button();
            prev.getStyleClass().add("openui-carousel-nav-btn");
            prev.setGraphic(IconGlyphs.createIcon("chevron-left", null, 15));
            prev.setOnAction(e -> scroller.setHvalue(Math.max(0.0, scroller.getHvalue() - 0.35)));

            Button next = new Button();
            next.getStyleClass().add("openui-carousel-nav-btn");
            next.setGraphic(IconGlyphs.createIcon("chevron-right", null, 15));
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
            List<Node> slides = new ArrayList<>(rawSlides.size());

            for (Object slideObj : rawSlides) {
                VBox slideBox = new VBox(8);
                slideBox.getStyleClass().add("openui-carousel-slide");
                ComponentSupport.setVariantClass(slideBox, "openui-carousel-slide-", variant, "card", "sunk");

                if (slideObj instanceof List<?> list) {
                    for (Object item : list) {
                        if (item instanceof UINode child) {
                            Node rendered = ctx.render(child);
                            if (rendered != null) slideBox.getChildren().add(rendered);
                        }
                    }
                } else if (slideObj instanceof UINode singleChild) {
                    Node rendered = ctx.render(singleChild);
                    if (rendered != null) slideBox.getChildren().add(rendered);
                }
                slides.add(slideBox);
            }

            track.getChildren().setAll(slides);
            if (wrapper.getProperties().get("openui.carousel.scroller") instanceof ScrollPane sp
                    && wrapper.getProperties().get("openui.carousel.controls") instanceof HBox controls) {
                fitCarouselSlides(track, sp.getViewportBounds().getWidth(), controls);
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
            sep.setOrientation("vertical".equalsIgnoreCase(orient) ? Orientation.VERTICAL : Orientation.HORIZONTAL);
            return true;
        }
    }

    // ── 10. Modal ────────────────────────────────────────────────────────────

    private static final class ModalState {
        Stage dialogStage;
        final VBox sheet = new VBox(14);
        final Label titleLbl = new Label();
        final VBox contentBox = new VBox(12);
        Binding openBinding;
        RenderContext lastCtx;
        boolean showing;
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
            state.titleLbl.getStyleClass().add("openui-modal-title");
            HBox.setHgrow(state.titleLbl, Priority.ALWAYS);

            Button closeBtn = new Button();
            closeBtn.getStyleClass().addAll("openui-btn", "openui-btn-tertiary", "openui-icon-btn");
            closeBtn.setGraphic(IconGlyphs.createIcon("x", null, 16));
            closeBtn.setOnAction(e -> closeModal(state));

            HBox header = new HBox(8, state.titleLbl, closeBtn);
            header.setAlignment(Pos.CENTER_LEFT);
            state.sheet.getChildren().addAll(header, new Separator(), state.contentBox);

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
            state.titleLbl.setText(title);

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

            Object openVal = state.openBinding != null ? ctx.read(state.openBinding) : node.props().raw("open");
            boolean shouldOpen = ComponentSupport.isTruthy(openVal);

            if (shouldOpen && !state.showing) {
                openModal(anchor, state, title, ctx);
            } else if (!shouldOpen && state.showing) {
                hideModal(state);
            } else if (state.dialogStage != null) {
                state.dialogStage.setTitle(title);
            }
            return true;
        }

        private void openModal(StackPane anchor, ModalState state, String title, RenderContext ctx) {
            state.showing = true;
            Scene ownerScene = anchor.getScene();
            if (ownerScene == null) {
                // Headless / test environment without window: render inline inside anchor
                anchor.getChildren().setAll(state.sheet);
                anchor.setManaged(true);
                anchor.setVisible(true);
                return;
            }
            anchor.setManaged(false);
            anchor.setVisible(false);
            anchor.getChildren().clear();

            if (state.dialogStage == null) {
                Stage stage = new Stage();
                Window ownerWindow = ownerScene.getWindow();
                if (ownerWindow != null) {
                    stage.initOwner(ownerWindow);
                    stage.initModality(Modality.WINDOW_MODAL);
                }
                StackPane wrapper = new StackPane(state.sheet);
                wrapper.getStyleClass().add("openui-root");
                if (ComponentSupport.isDark(ctx)) {
                    wrapper.getStyleClass().add("openui-dark");
                }
                wrapper.setPadding(new Insets(16));

                Scene modalScene = new Scene(wrapper);
                modalScene.getStylesheets().addAll(ownerScene.getStylesheets());
                modalScene.setOnKeyPressed(ke -> {
                    if (ke.getCode() == KeyCode.ESCAPE) {
                        closeModal(state);
                    }
                });
                stage.setScene(modalScene);
                stage.setOnCloseRequest(e -> closeModal(state));
                state.dialogStage = stage;
            }
            state.dialogStage.setTitle(title);
            if (!state.dialogStage.isShowing()) {
                state.dialogStage.show();
            }
        }

        private void hideModal(ModalState state) {
            state.showing = false;
            if (state.dialogStage != null && state.dialogStage.isShowing()) {
                state.dialogStage.hide();
            }
        }

        private void closeModal(ModalState state) {
            hideModal(state);
            if (state.openBinding != null && state.lastCtx != null) {
                state.lastCtx.write(state.openBinding, false);
            }
        }
    }
}
