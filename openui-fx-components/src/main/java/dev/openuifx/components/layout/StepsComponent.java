package dev.openuifx.components.layout;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.MarkdownBuilder;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Objects;

/** Steps: a numbered list of steps. */
public final class StepsComponent implements FxComponent {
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

                // react-ui renders details with its MarkDownRenderer, without remark-gfm.
                mdBox = MarkdownBuilder.create("", ctx, false);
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
                MarkdownBuilder.update(mdBox, ComponentSupport.jsText(rawDetails), ctx);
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
