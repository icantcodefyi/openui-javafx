package dev.openuifx.components.display;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.content.ContentComponents;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Data Display components (6):
 * Icon, Tag, TagBlock, EntityList, ListBlock, ListItem.
 */
public final class DisplayComponents {

    private DisplayComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Icon", new IconComponent());
        registry.register("Tag", new TagComponent());
        registry.register("TagBlock", new TagBlockComponent());
        registry.register("EntityList", new EntityListComponent());
        registry.register("ListBlock", new ListBlockComponent());
        registry.register("ListItem", new ListItemComponent());
    }

    // ── 25. Icon ─────────────────────────────────────────────────────────────

    public static final class IconComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            StackPane box = IconGlyphs.createIcon(
                    ComponentSupport.str(node.props(), "name", ""),
                    ComponentSupport.strOrNull(node.props(), "category"),
                    16
            );
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof StackPane box)) return false;
            String name = ComponentSupport.str(node.props(), "name", "");
            IconGlyphs.updateIcon(
                    box,
                    name,
                    ComponentSupport.strOrNull(node.props(), "category"),
                    box.getPrefWidth() > 0 ? box.getPrefWidth() : 16
            );
            box.setFocusTraversable(false);
            AccessibilitySupport.setAccessibleText(box, AccessibilitySupport.humanizeName(name));
            return true;
        }
    }

    // ── 26. Tag ──────────────────────────────────────────────────────────────

    public static final class TagComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            HBox tag = new HBox(4);
            tag.getStyleClass().add("openui-tag");
            tag.setAlignment(Pos.CENTER_LEFT);
            tag.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            update(tag, node, ctx);
            return tag;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof HBox tag)) return false;
            String text = ComponentSupport.str(node.props(), "text", "");
            String size = ComponentSupport.str(node.props(), "size", "md");
            String variant = ComponentSupport.str(node.props(), "variant", "neutral").toLowerCase(Locale.ROOT);

            ComponentSupport.setVariantClass(tag, "openui-tag-", size, "sm", "md", "lg");
            ComponentSupport.setVariantClass(tag, "openui-tag-", variant,
                    "neutral", "info", "success", "warning", "danger");

            UINode iconNode = ComponentSupport.uiChild(node.props(), "icon");
            Label open;
            Circle dot;
            StackPane iconSlot;
            Label lbl;
            Label close;
            if (tag.getProperties().get("openui.tag.lbl") instanceof Label existingLbl) {
                open = (Label) tag.getProperties().get("openui.tag.open");
                dot = (Circle) tag.getProperties().get("openui.tag.dot");
                iconSlot = (StackPane) tag.getProperties().get("openui.tag.iconSlot");
                lbl = existingLbl;
                close = (Label) tag.getProperties().get("openui.tag.close");
            } else {
                open = new Label("[");
                open.getStyleClass().add("openui-tag-bracket");
                open.setFocusTraversable(false);
                open.setAccessibleText("");

                dot = new Circle(2.75);
                dot.getStyleClass().add("openui-tag-dot");
                AccessibilitySupport.markDecorative(dot);

                iconSlot = new StackPane();
                AccessibilitySupport.markDecorative(iconSlot);

                lbl = new Label();
                lbl.getStyleClass().add("openui-tag-label");
                lbl.setMinWidth(Region.USE_PREF_SIZE);

                close = new Label("]");
                close.getStyleClass().add("openui-tag-bracket");
                close.setFocusTraversable(false);
                close.setAccessibleText("");

                tag.getChildren().setAll(open, dot, lbl, close);
                tag.getProperties().put("openui.tag.open", open);
                tag.getProperties().put("openui.tag.dot", dot);
                tag.getProperties().put("openui.tag.iconSlot", iconSlot);
                tag.getProperties().put("openui.tag.lbl", lbl);
                tag.getProperties().put("openui.tag.close", close);
            }

            if (iconNode != null) {
                double iconPx = switch (size.toLowerCase(Locale.ROOT)) {
                    case "sm" -> 11;
                    case "lg" -> 13;
                    default -> 12;
                };
                Node renderedIcon = ctx.render(iconNode);
                if (renderedIcon instanceof StackPane sp) {
                    IconGlyphs.updateIcon(sp,
                            ComponentSupport.str(iconNode.props(), "name", ""),
                            ComponentSupport.strOrNull(iconNode.props(), "category"),
                            iconPx);
                }
                if (renderedIcon != null) {
                    AccessibilitySupport.markDecorative(renderedIcon);
                    ComponentSupport.reconcileNodes(iconSlot.getChildren(), List.of(renderedIcon));
                    ComponentSupport.reconcileNodes(tag.getChildren(), List.of(open, iconSlot, lbl, close));
                }
            } else {
                if (!iconSlot.getChildren().isEmpty()) iconSlot.getChildren().clear();
                ComponentSupport.reconcileNodes(tag.getChildren(), List.of(open, dot, lbl, close));
            }

            String upper = text.toUpperCase(Locale.ROOT);
            if (!upper.equals(lbl.getText())) lbl.setText(upper);
            AccessibilitySupport.setAccessibleText(lbl, text);
            AccessibilitySupport.setAccessibleText(tag, text);
            return true;
        }
    }

    // ── 27. TagBlock ─────────────────────────────────────────────────────────

    public static final class TagBlockComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            FlowPane pane = new FlowPane(6, 4);
            pane.getStyleClass().add("openui-tag-block");
            update(pane, node, ctx);
            return pane;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof FlowPane pane)) return false;
            String size = ComponentSupport.str(node.props(), "size", "md");
            List<String> tags = ComponentSupport.stringList(node.props(), "tags");
            @SuppressWarnings("unchecked")
            List<TagPill> pool = (List<TagPill>) pane.getProperties()
                    .computeIfAbsent("openui.tagblock.pills", k -> new ArrayList<TagPill>());
            while (pool.size() > tags.size()) pool.remove(pool.size() - 1);
            List<Node> pills = new ArrayList<>(tags.size());
            for (int i = 0; i < tags.size(); i++) {
                String tag = tags.get(i);
                if (i == pool.size()) pool.add(new TagPill());
                TagPill pill = pool.get(i);
                String sizeClass = "openui-tag-" + size;
                if (!sizeClass.equals(pill.sizeClass)) {
                    if (pill.sizeClass != null) pill.box.getStyleClass().remove(pill.sizeClass);
                    pill.box.getStyleClass().add(sizeClass);
                    pill.sizeClass = sizeClass;
                }
                String text = tag.toUpperCase(Locale.ROOT);
                if (!text.equals(pill.label.getText())) pill.label.setText(text);
                AccessibilitySupport.setAccessibleText(pill.label, tag);
                AccessibilitySupport.setAccessibleText(pill.box, tag);
                pills.add(pill.box);
            }
            ComponentSupport.reconcileNodes(pane.getChildren(), pills);
            return true;
        }

        private static final class TagPill {
            final HBox box = new HBox(3);
            final Label label = new Label();
            String sizeClass;

            TagPill() {
                box.getStyleClass().addAll("openui-tag", "openui-tag-neutral");
                box.setAlignment(Pos.CENTER_LEFT);
                box.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
                Label open = new Label("[");
                open.getStyleClass().add("openui-tag-bracket");
                open.setFocusTraversable(false);
                open.setAccessibleText("");
                label.getStyleClass().add("openui-tag-label");
                label.setMinWidth(Region.USE_PREF_SIZE);
                Label close = new Label("]");
                close.getStyleClass().add("openui-tag-bracket");
                close.setFocusTraversable(false);
                close.setAccessibleText("");
                box.getChildren().addAll(open, label, close);
            }
        }
    }

    // ── 28. EntityList ───────────────────────────────────────────────────────

    public static final class EntityListComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(0);
            box.getStyleClass().add("openui-entity-list");
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String size = ComponentSupport.str(node.props(), "size", "default");
            boolean isSmall = "small".equalsIgnoreCase(size);
            ComponentSupport.setStyleFlag(box, "openui-entity-list-small", isSmall);

            List<Map<String, Object>> specs = new ArrayList<>();
            List<String> kinds = new ArrayList<>();
            if (!isSmall) {
                Map<String, Object> header = ComponentSupport.asMap(node.props().raw("header"));
                if (!header.isEmpty()) {
                    specs.add(header);
                    kinds.add("openui-entity-header");
                }
            }
            for (Object r : node.props().list("rows")) {
                Map<String, Object> m = ComponentSupport.asMap(r);
                if (!m.isEmpty()) {
                    specs.add(m);
                    kinds.add(null);
                }
            }
            if (!isSmall) {
                Map<String, Object> footer = ComponentSupport.asMap(node.props().raw("footer"));
                if (!footer.isEmpty()) {
                    specs.add(footer);
                    kinds.add("openui-entity-footer");
                }
            }

            @SuppressWarnings("unchecked")
            List<EntityRow> pool = (List<EntityRow>) box.getProperties()
                    .computeIfAbsent("openui.entity.rows", k -> new ArrayList<EntityRow>());
            while (pool.size() > specs.size()) pool.remove(pool.size() - 1);
            List<Node> rowNodes = new ArrayList<>(specs.size());
            for (int i = 0; i < specs.size(); i++) {
                if (i == pool.size()) pool.add(new EntityRow());
                EntityRow row = pool.get(i);
                row.update(specs.get(i), kinds.get(i), i == specs.size() - 1);
                rowNodes.add(row.row);
            }
            ComponentSupport.reconcileNodes(box.getChildren(), rowNodes);
            return true;
        }

        private static final class EntityRow {
            final Label left = new Label();
            final Label right = new Label();
            final HBox row;

            EntityRow() {
                left.getStyleClass().add("openui-entity-left");
                left.setWrapText(true);
                Region spacer = new Region();
                AccessibilitySupport.markDecorative(spacer);
                HBox.setHgrow(spacer, Priority.ALWAYS);
                right.getStyleClass().add("openui-entity-right");
                right.setMinWidth(Region.USE_PREF_SIZE);
                row = new HBox(12, left, spacer, right);
                row.getStyleClass().add("openui-entity-row");
                row.setAlignment(Pos.CENTER_LEFT);
                row.setAccessibleRole(AccessibleRole.LIST_ITEM);
            }

            void update(Map<String, Object> m, String extraClass, boolean last) {
                boolean isHeader = "openui-entity-header".equals(extraClass);
                String l = ComponentSupport.mapStr(m, "left", "");
                String r = ComponentSupport.mapStr(m, "right", "");
                String rightVariant = ComponentSupport.mapStr(m, "rightVariant", "text");
                String lText = isHeader ? l.toUpperCase(Locale.ROOT) : l;
                String rText = isHeader ? r.toUpperCase(Locale.ROOT) : r;
                if (!lText.equals(left.getText())) left.setText(lText);
                if (!rText.equals(right.getText())) right.setText(rText);
                AccessibilitySupport.setAccessibleText(left, l);
                AccessibilitySupport.setAccessibleText(right, r);
                ComponentSupport.setStyleFlag(right, "openui-entity-number", "number".equalsIgnoreCase(rightVariant));
                ComponentSupport.setStyleFlag(row, "openui-entity-header", isHeader);
                ComponentSupport.setStyleFlag(row, "openui-entity-footer", "openui-entity-footer".equals(extraClass));
                ComponentSupport.setStyleFlag(row, "openui-entity-row-last", last);
                AccessibilitySupport.setAccessibleText(row,
                        !isHeader && !l.isBlank() && !r.isBlank() ? l + ": " + r : null);
            }
        }
    }

    // ── 29. ListBlock & 30. ListItem ─────────────────────────────────────────

    public static final class ListBlockComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(6);
            box.getStyleClass().add("openui-list-block");
            update(box, node, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "number");
            String size = ComponentSupport.str(node.props(), "size", "default");
            boolean isSmall = "small".equalsIgnoreCase(size);
            List<UINode> items = ComponentSupport.uiChildren(node.props(), "items");

            @SuppressWarnings("unchecked")
            List<AccessibilitySupport.AccessibleHBox> pool = (List<AccessibilitySupport.AccessibleHBox>) box.getProperties()
                    .computeIfAbsent("openui.listblock.rows", k -> new ArrayList<AccessibilitySupport.AccessibleHBox>());
            while (pool.size() > items.size()) pool.remove(pool.size() - 1);
            List<Node> rows = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                UINode item = items.get(i);
                if (i == pool.size()) pool.add(new AccessibilitySupport.AccessibleHBox(10));
                AccessibilitySupport.AccessibleHBox row = pool.get(i);
                populateListItemRow(row, item, i + 1, variant, isSmall, ctx);
                ComponentSupport.setStyleFlag(row, "openui-list-item-last", i == items.size() - 1);
                rows.add(row);
            }
            ComponentSupport.reconcileNodes(box.getChildren(), rows);
            ComponentSupport.applyStreamingState(box, ctx);
            return true;
        }

        static AccessibilitySupport.AccessibleHBox buildListItemRow(UINode item, int number, String variant, boolean isSmall, RenderContext ctx) {
            AccessibilitySupport.AccessibleHBox row = new AccessibilitySupport.AccessibleHBox(10);
            populateListItemRow(row, item, number, variant, isSmall, ctx);
            return row;
        }

        static void populateListItemRow(AccessibilitySupport.AccessibleHBox row, UINode item, int number, String variant, boolean isSmall, RenderContext ctx) {
            String title = ComponentSupport.str(item.props(), "title", "");
            String subtitle = ComponentSupport.str(item.props(), "subtitle", "");
            Map<String, Object> imgMap = ComponentSupport.asMap(item.props().raw("image"));
            String actionLabel = ComponentSupport.str(item.props(), "actionLabel", "");
            ActionRef action = item.props().action("action");

            ListRowParts parts = (ListRowParts) row.getProperties().computeIfAbsent("openui.listrow.parts", k -> new ListRowParts());
            parts.action = action;
            parts.ctx = ctx;
            ComponentSupport.setStyleFlag(row, "openui-list-item", true);
            ComponentSupport.setStyleFlag(row, "openui-list-item-small", isSmall);
            row.setAlignment(Pos.CENTER_LEFT);
            List<Node> kids = new ArrayList<>(4);

            if ("image".equalsIgnoreCase(variant) && !imgMap.isEmpty()) {
                double dim = isSmall ? 32 : 42;
                if (parts.thumb == null) {
                    parts.thumb = new StackPane();
                    parts.thumb.getStyleClass().add("openui-image-frame");
                    parts.thumb.setAlignment(Pos.CENTER);
                }
                StackPane thumb = parts.thumb;
                ContentComponents.updateImageFrame(thumb,
                        ComponentSupport.mapStr(imgMap, "src", ""),
                        AccessibilitySupport.firstNonBlank(ComponentSupport.mapStr(imgMap, "alt", ""), title, "Item image"),
                        dim, dim, ctx
                );
                thumb.setMinSize(dim, dim);
                thumb.setPrefSize(dim, dim);
                thumb.setMaxSize(dim, dim);
                kids.add(thumb);
            } else {
                String badgeText = String.format("%02d", number);
                if (!badgeText.equals(parts.badge.getText())) parts.badge.setText(badgeText);
                kids.add(parts.badge);
            }

            if (!title.equals(parts.title.getText())) parts.title.setText(title);
            List<Node> textKids = new ArrayList<>(2);
            textKids.add(parts.title);
            if (!subtitle.isEmpty()) {
                if (!subtitle.equals(parts.subtitle.getText())) parts.subtitle.setText(subtitle);
                textKids.add(parts.subtitle);
            }
            ComponentSupport.reconcileNodes(parts.textCol.getChildren(), textKids);
            kids.add(parts.textCol);

            if (action != null) {
                ComponentSupport.setStyleFlag(row, "openui-list-item-clickable", true);
                if (!actionLabel.isEmpty()) {
                    String upper = actionLabel.toUpperCase(Locale.ROOT);
                    if (!upper.equals(parts.actionLabel.getText())) parts.actionLabel.setText(upper);
                    AccessibilitySupport.setAccessibleText(parts.actionLabel, actionLabel);
                    kids.add(parts.actionLabel);
                }
                kids.add(parts.chevron);
                ComponentSupport.reconcileNodes(row.getChildren(), kids);

                String accText = actionLabel.isBlank()
                        ? AccessibilitySupport.firstNonBlank(title, "Item " + number)
                        : (title.isBlank() ? actionLabel : title + ", " + actionLabel);
                row.setAccessibleRole(AccessibleRole.BUTTON);
                AccessibilitySupport.setAccessibleText(row, accText);
                AccessibilitySupport.setAccessibleHelp(row, subtitle);
                row.setFocusTraversable(true);
                Runnable fireAction = () -> ComponentSupport.dispatchIfPresent(parts.action, parts.ctx);
                row.setOnMouseClicked(e -> fireAction.run());
                row.setOnFire(fireAction);
            } else {
                ComponentSupport.reconcileNodes(row.getChildren(), kids);
                ComponentSupport.setStyleFlag(row, "openui-list-item-clickable", false);
                row.setAccessibleRole(AccessibleRole.LIST_ITEM);
                AccessibilitySupport.setAccessibleText(row, title);
                AccessibilitySupport.setAccessibleHelp(row, subtitle);
                row.setFocusTraversable(false);
                row.setOnMouseClicked(null);
                row.setOnFire(null);
            }
        }
    }

    /** Children of one list row, reused across frames so the row is patched in place. */
    private static final class ListRowParts {
        final Label badge = new Label();
        final VBox textCol = new VBox(2);
        final Label title = new Label();
        final Label subtitle = new Label();
        final Label actionLabel = new Label();
        final Node chevron = IconGlyphs.createIcon("chevron-right", null, 15);
        StackPane thumb;
        ActionRef action;
        RenderContext ctx;

        ListRowParts() {
            badge.getStyleClass().add("openui-list-badge");
            badge.setFocusTraversable(false);
            badge.setAccessibleText("");
            title.getStyleClass().add("openui-list-title");
            title.setWrapText(true);
            subtitle.getStyleClass().add("openui-list-subtitle");
            subtitle.setWrapText(true);
            HBox.setHgrow(textCol, Priority.ALWAYS);
            actionLabel.getStyleClass().add("openui-list-action-label");
            actionLabel.setMinWidth(Region.USE_PREF_SIZE);
            AccessibilitySupport.markDecorative(chevron);
        }
    }

    public static final class ListItemComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            return ListBlockComponent.buildListItemRow(node, 1, "number", false, ctx);
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof AccessibilitySupport.AccessibleHBox box)) return false;
            ListBlockComponent.populateListItemRow(box, node, 1, "number", false, ctx);
            return true;
        }
    }
}
