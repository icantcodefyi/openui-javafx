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
            List<Node> pills = new ArrayList<>(tags.size());
            for (String tag : tags) {
                HBox box = new HBox(3);
                box.getStyleClass().addAll("openui-tag", "openui-tag-neutral", "openui-tag-" + size);
                box.setAlignment(Pos.CENTER_LEFT);
                box.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

                Label open = new Label("[");
                open.getStyleClass().add("openui-tag-bracket");
                open.setFocusTraversable(false);
                open.setAccessibleText("");
                Label lbl = new Label(tag.toUpperCase(Locale.ROOT));
                lbl.getStyleClass().add("openui-tag-label");
                lbl.setMinWidth(Region.USE_PREF_SIZE);
                AccessibilitySupport.setAccessibleText(lbl, tag);
                Label close = new Label("]");
                close.getStyleClass().add("openui-tag-bracket");
                close.setFocusTraversable(false);
                close.setAccessibleText("");

                box.getChildren().addAll(open, lbl, close);
                AccessibilitySupport.setAccessibleText(box, tag);
                pills.add(box);
            }
            pane.getChildren().setAll(pills);
            return true;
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

            List<Node> rowNodes = new ArrayList<>();
            if (!isSmall) {
                Map<String, Object> header = ComponentSupport.asMap(node.props().raw("header"));
                if (!header.isEmpty()) {
                    HBox hRow = buildEntityRow(header, "openui-entity-header");
                    rowNodes.add(hRow);
                }
            }

            List<Object> rows = node.props().list("rows");
            for (Object r : rows) {
                Map<String, Object> m = ComponentSupport.asMap(r);
                if (!m.isEmpty()) {
                    rowNodes.add(buildEntityRow(m, null));
                }
            }

            if (!isSmall) {
                Map<String, Object> footer = ComponentSupport.asMap(node.props().raw("footer"));
                if (!footer.isEmpty()) {
                    rowNodes.add(buildEntityRow(footer, "openui-entity-footer"));
                }
            }
            if (!rowNodes.isEmpty()) {
                rowNodes.get(rowNodes.size() - 1).getStyleClass().add("openui-entity-row-last");
            }

            box.getChildren().setAll(rowNodes);
            return true;
        }

        private HBox buildEntityRow(Map<String, Object> m, String extraClass) {
            boolean isHeader = "openui-entity-header".equals(extraClass);
            String left = ComponentSupport.mapStr(m, "left", "");
            String right = ComponentSupport.mapStr(m, "right", "");
            String rightVariant = ComponentSupport.mapStr(m, "rightVariant", "text");

            Label lLbl = new Label(isHeader ? left.toUpperCase(Locale.ROOT) : left);
            lLbl.getStyleClass().add("openui-entity-left");
            lLbl.setWrapText(true);
            AccessibilitySupport.setAccessibleText(lLbl, left);

            Region spacer = new Region();
            AccessibilitySupport.markDecorative(spacer);
            HBox.setHgrow(spacer, Priority.ALWAYS);

            Label rLbl = new Label(isHeader ? right.toUpperCase(Locale.ROOT) : right);
            rLbl.getStyleClass().add("openui-entity-right");
            rLbl.setMinWidth(Region.USE_PREF_SIZE);
            AccessibilitySupport.setAccessibleText(rLbl, right);
            if ("number".equalsIgnoreCase(rightVariant)) {
                rLbl.getStyleClass().add("openui-entity-number");
            }

            HBox row = new HBox(12, lLbl, spacer, rLbl);
            row.getStyleClass().add("openui-entity-row");
            if (extraClass != null) row.getStyleClass().add(extraClass);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setAccessibleRole(AccessibleRole.LIST_ITEM);
            if (!isHeader && !left.isBlank() && !right.isBlank()) {
                AccessibilitySupport.setAccessibleText(row, left + ": " + right);
            }
            return row;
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

            List<Node> rows = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                UINode item = items.get(i);
                HBox row = buildListItemRow(item, i + 1, variant, isSmall, ctx);
                if (i == items.size() - 1) row.getStyleClass().add("openui-list-item-last");
                rows.add(row);
            }
            box.getChildren().setAll(rows);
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

            row.getChildren().clear();
            ComponentSupport.setStyleFlag(row, "openui-list-item", true);
            ComponentSupport.setStyleFlag(row, "openui-list-item-small", isSmall);
            row.setAlignment(Pos.CENTER_LEFT);

            if ("image".equalsIgnoreCase(variant) && !imgMap.isEmpty()) {
                double dim = isSmall ? 32 : 42;
                StackPane thumb = ContentComponents.buildImageFrame(
                        ComponentSupport.mapStr(imgMap, "src", ""),
                        AccessibilitySupport.firstNonBlank(ComponentSupport.mapStr(imgMap, "alt", ""), title, "Item image"),
                        dim, dim
                );
                thumb.setMinSize(dim, dim);
                thumb.setPrefSize(dim, dim);
                thumb.setMaxSize(dim, dim);
                row.getChildren().add(thumb);
            } else {
                Label badge = new Label(String.format("%02d", number));
                badge.getStyleClass().add("openui-list-badge");
                badge.setFocusTraversable(false);
                badge.setAccessibleText("");
                row.getChildren().add(badge);
            }

            VBox textCol = new VBox(2);
            Label tLbl = new Label(title);
            tLbl.getStyleClass().add("openui-list-title");
            tLbl.setWrapText(true);
            textCol.getChildren().add(tLbl);
            if (!subtitle.isEmpty()) {
                Label sLbl = new Label(subtitle);
                sLbl.getStyleClass().add("openui-list-subtitle");
                sLbl.setWrapText(true);
                textCol.getChildren().add(sLbl);
            }
            HBox.setHgrow(textCol, Priority.ALWAYS);
            row.getChildren().add(textCol);

            if (action != null) {
                ComponentSupport.setStyleFlag(row, "openui-list-item-clickable", true);
                if (!actionLabel.isEmpty()) {
                    Label al = new Label(actionLabel.toUpperCase(Locale.ROOT));
                    al.getStyleClass().add("openui-list-action-label");
                    al.setMinWidth(Region.USE_PREF_SIZE);
                    AccessibilitySupport.setAccessibleText(al, actionLabel);
                    row.getChildren().add(al);
                }
                Node chevron = IconGlyphs.createIcon("chevron-right", null, 15);
                AccessibilitySupport.markDecorative(chevron);
                row.getChildren().add(chevron);

                String accText = actionLabel.isBlank()
                        ? AccessibilitySupport.firstNonBlank(title, "Item " + number)
                        : (title.isBlank() ? actionLabel : title + ", " + actionLabel);
                row.setAccessibleRole(AccessibleRole.BUTTON);
                AccessibilitySupport.setAccessibleText(row, accText);
                AccessibilitySupport.setAccessibleHelp(row, subtitle);
                row.setFocusTraversable(true);
                Runnable fireAction = () -> ComponentSupport.dispatchIfPresent(action, ctx);
                row.setOnMouseClicked(e -> fireAction.run());
                row.setOnFire(fireAction);
            } else {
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
