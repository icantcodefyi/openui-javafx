package dev.openuifx.components.tables;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;

/**
 * Table components (3): Table, Col, EditableTable.
 */
public final class TableComponents {

    private TableComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Table", new TableComponent());
        registry.register("Col", new ColComponent());
        registry.register("EditableTable", new EditableTableComponent());
    }

    public static final class TableComponent implements FxComponent {
        private final TableRenderer impl = new TableRenderer();

        @Override
        public Node create(UINode node, RenderContext ctx) {
            return impl.create(node, ctx);
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            return impl.update(existing, node, ctx);
        }
    }

    public static final class ColComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            Label l = new Label();
            l.getStyleClass().add("openui-table-header-cell");
            l.setAccessibleRole(AccessibleRole.TABLE_COLUMN);
            update(l, node, ctx);
            return l;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof Label l)) return false;
            String label = ComponentSupport.str(node.props(), "label", "");
            l.setText(label);
            AccessibilitySupport.setAccessibleText(l, label);
            return true;
        }
    }

    public static final class EditableTableComponent implements FxComponent {
        private final EditableTableRenderer impl = new EditableTableRenderer();

        @Override
        public Node create(UINode node, RenderContext ctx) {
            return impl.create(node, ctx);
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            return impl.update(existing, node, ctx);
        }
    }
}
