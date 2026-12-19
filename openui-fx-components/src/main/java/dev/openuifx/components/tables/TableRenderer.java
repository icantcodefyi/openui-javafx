package dev.openuifx.components.tables;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.PlotterMotion;
import dev.openuifx.components.support.SidewaysScroller;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.CacheHint;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders {@code Table}: a read-only grid of columns, paged ten rows at a time, that keeps its
 * header and cell nodes while rows stream in.
 */
final class TableRenderer implements FxComponent {

    private static final int PAGE_SIZE = 10;

    private record ColDef(String label, List<Object> data, String type) {}

    private record Page(int index, List<ColDef> columns, boolean streaming) {}

    private static final class TableState {
        int currentPage = 0;
        int lastTotalPages = -1;
        int lastTotalRows = -1;
        List<ColDef> lastCols = List.of();
        Page rendered;
        RenderContext lastCtx;
        final GridPane grid = new GridPane();
        final HBox pager = new HBox(8);
        final Label pageInfo = new Label();
        final Button prevBtn = new Button();
        final Button nextBtn = new Button();
        // Grid children are pooled by position so a frame patches them instead of rebuilding.
        final List<HeaderSlot> headers = new ArrayList<>();
        final List<List<CellSlot>> cells = new ArrayList<>();
        HBox emptyRow;
        Label emptyLabel;
    }

    private static final class HeaderSlot {
        final Label label = new Label();
        final HBox wrap = new HBox(label);
        final ColumnConstraints constraints = new ColumnConstraints();

        HeaderSlot() {
            label.getStyleClass().add("openui-table-header-cell");
            label.setAccessibleRole(AccessibleRole.TABLE_COLUMN);
            label.setMaxWidth(Double.MAX_VALUE);
            label.setWrapText(true);
            label.setMinHeight(Region.USE_PREF_SIZE);
            wrap.getStyleClass().add("openui-table-header-row");
            HBox.setHgrow(label, Priority.ALWAYS);
            constraints.setHgrow(Priority.ALWAYS);
            constraints.setFillWidth(true);
        }
    }

    private static final class CellSlot {
        final HBox wrap = new HBox(6);
        Label label;

        CellSlot() {
            wrap.getStyleClass().add("openui-table-row");
        }

        Label label() {
            if (label == null) {
                label = new Label();
                label.getStyleClass().add("openui-table-cell");
                label.setAccessibleRole(AccessibleRole.TABLE_CELL);
                label.setMinHeight(Region.USE_PREF_SIZE);
                label.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(label, Priority.ALWAYS);
            }
            return label;
        }
    }

    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox wrapper = new VBox(8);
        wrapper.getStyleClass().add("openui-table-wrapper");

        TableState state = new TableState();
        state.grid.getStyleClass().add("openui-table-grid");
        state.grid.setMaxWidth(Double.MAX_VALUE);
        state.grid.setAccessibleRole(AccessibleRole.TABLE_VIEW);

        setUpPagerButton(state.prevBtn, "chevron-left", "Previous page");
        state.prevBtn.setOnAction(e -> {
            if (state.currentPage > 0) {
                state.currentPage--;
                renderPage(state);
            }
        });
        setUpPagerButton(state.nextBtn, "chevron-right", "Next page");
        state.nextBtn.setOnAction(e -> {
            if (state.currentPage < totalPages(state.lastCols) - 1) {
                state.currentPage++;
                renderPage(state);
            }
        });

        state.pageInfo.getStyleClass().add("openui-table-page-label");
        state.pager.getStyleClass().add("openui-table-pagination");
        state.pager.setAlignment(Pos.CENTER_RIGHT);
        state.pager.getChildren().addAll(state.prevBtn, state.pageInfo, state.nextBtn);

        wrapper.getChildren().addAll(new SidewaysScroller(state.grid), state.pager);
        wrapper.getProperties().put("openui.table.state", state);
        update(wrapper, node, ctx);
        PlotterMotion.animateEntrance(wrapper, ctx);
        return wrapper;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox wrapper)) return false;
        if (!(wrapper.getProperties().get("openui.table.state") instanceof TableState state)) return false;

        List<UINode> colNodes = ComponentSupport.uiChildren(node.props(), "columns");
        List<ColDef> cols = new ArrayList<>(colNodes.size());
        for (UINode col : colNodes) {
            String label = ComponentSupport.str(col.props(), "label", "");
            String type = ComponentSupport.str(col.props(), "type", "string");
            List<Object> data = col.props().list("data");
            if (data == null || data.isEmpty()) {
                Object raw = col.props().raw("data");
                data = ComponentSupport.asList(raw);
            }
            cols.add(new ColDef(label, data, type));
        }

        state.lastCols = cols;
        state.lastCtx = ctx;
        renderPage(state);
        ComponentSupport.applyStreamingState(wrapper, ctx);
        return true;
    }

    private static void setUpPagerButton(Button button, String icon, String accessibleText) {
        button.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-btn-small");
        button.setAccessibleText(accessibleText);
        Node glyph = IconGlyphs.createIcon(icon, null, 14);
        AccessibilitySupport.markDecorative(glyph);
        button.setGraphic(glyph);
    }

    private int rowCount(List<ColDef> cols) {
        return cols.stream().mapToInt(c -> c.data().size()).max().orElse(0);
    }

    private int totalPages(List<ColDef> cols) {
        int rows = rowCount(cols);
        return Math.max(1, (int) Math.ceil(rows / (double) PAGE_SIZE));
    }

    private void renderPage(TableState state) {
        List<ColDef> cols = state.lastCols;
        boolean streaming = state.lastCtx != null && state.lastCtx.isStreaming();
        int totalRows = rowCount(cols);
        int totalPages = totalPages(cols);
        state.currentPage = Math.min(state.currentPage, totalPages - 1);
        int start = state.currentPage * PAGE_SIZE;
        int end = Math.min(start + PAGE_SIZE, totalRows);

        // Snapshot only the visible scalar cells. Off-page edits still go into lastCols.
        List<ColDef> visible = new ArrayList<>(cols.size());
        for (ColDef col : cols) {
            int size = col.data().size();
            var values = col.data().subList(Math.min(start, size), Math.min(end, size));
            visible.add(new ColDef(col.label(), new ArrayList<>(values), col.type()));
        }
        var page = new Page(state.currentPage, visible, streaming);
        if (page.equals(state.rendered)) {
            if (state.lastTotalPages != totalPages || state.lastTotalRows != totalRows) {
                updatePager(state, totalPages, totalRows, cols);
            }
            if (streaming) {
                if (!state.grid.isCache()) {
                    state.grid.setCacheHint(CacheHint.SPEED);
                    state.grid.setCache(true);
                }
            } else if (state.grid.isCache()) {
                state.grid.setCache(false);
            }
            return;
        }
        if (state.grid.isCache()) state.grid.setCache(false);
        state.rendered = null;

        GridPane grid = state.grid;
        List<Node> children = new ArrayList<>();
        if (cols.isEmpty()) {
            AccessibilitySupport.setAccessibleText(grid, streaming ? "Table" : "Empty table");
            grid.getColumnConstraints().clear();
            HBox empty = emptyRow(state);
            // Reserve the header band until the first Col resolves.
            GridPane.setMargin(empty, streaming ? new Insets(33, 0, 0, 0) : null);
            GridPane.setConstraints(empty, 0, 0, 1, 1);
            children.add(empty);
            ComponentSupport.reconcileNodes(grid.getChildren(), children);
            state.pager.setVisible(false);
            state.pager.setManaged(false);
            state.rendered = page;
            return;
        }

        while (state.headers.size() < cols.size()) state.headers.add(new HeaderSlot());
        while (state.headers.size() > cols.size()) state.headers.remove(state.headers.size() - 1);
        List<ColumnConstraints> constraints = new ArrayList<>(cols.size());
        for (int c = 0; c < cols.size(); c++) {
            HeaderSlot header = state.headers.get(c);
            boolean isNum = "number".equalsIgnoreCase(cols.get(c).type());
            header.constraints.setMinWidth(isNum ? 88 : 72);
            constraints.add(header.constraints);

            String colLabel = cols.get(c).label();
            Label hdr = header.label;
            if (!colLabel.equals(hdr.getText())) hdr.setText(colLabel);
            AccessibilitySupport.setAccessibleText(hdr, colLabel);
            hdr.setAlignment(isNum ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            hdr.setTextAlignment(isNum ? javafx.scene.text.TextAlignment.RIGHT : javafx.scene.text.TextAlignment.LEFT);
            header.wrap.setAlignment(isNum ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            GridPane.setConstraints(header.wrap, c, 0);
            children.add(header.wrap);
        }
        if (!grid.getColumnConstraints().equals(constraints)) grid.getColumnConstraints().setAll(constraints);

        int pageRows = Math.max(0, end - start);
        while (state.cells.size() > pageRows) state.cells.remove(state.cells.size() - 1);
        if (totalRows == 0) {
            HBox empty = emptyRow(state);
            GridPane.setMargin(empty, null);
            GridPane.setConstraints(empty, 0, 1, cols.size(), 1);
            children.add(empty);
        } else {
            for (int ri = start; ri < end; ri++) {
                int gridRow = (ri - start) + 1;
                boolean isLastRow = (ri == end - 1);
                if (state.cells.size() < gridRow) state.cells.add(new ArrayList<>());
                List<CellSlot> rowSlots = state.cells.get(gridRow - 1);
                while (rowSlots.size() < cols.size()) rowSlots.add(new CellSlot());
                while (rowSlots.size() > cols.size()) rowSlots.remove(rowSlots.size() - 1);
                for (int ci = 0; ci < cols.size(); ci++) {
                    ColDef col = cols.get(ci);
                    Object cell = ri < col.data().size() ? col.data().get(ri) : null;
                    boolean isNum = "number".equalsIgnoreCase(col.type());
                    boolean isAction = "action".equalsIgnoreCase(col.type());

                    CellSlot slot = rowSlots.get(ci);
                    HBox cellWrap = slot.wrap;
                    ComponentSupport.setStyleFlag(cellWrap, "openui-table-cell-action", isAction);
                    ComponentSupport.setStyleFlag(cellWrap, "openui-table-row-last", isLastRow);
                    cellWrap.setAlignment(isNum ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);

                    // Components need reconciliation each frame. Other objects may be mutable.
                    if (cell != null && !(cell instanceof String || cell instanceof Double || cell instanceof Boolean))
                        page = null;
                    List<Node> content = new ArrayList<>(1);
                    if (cell instanceof UINode uiCell && state.lastCtx != null) {
                        Node rendered = state.lastCtx.render(uiCell);
                        if (rendered != null) {
                            if (isAction && rendered instanceof Region r) r.setMinWidth(Region.USE_PREF_SIZE);
                            content.add(rendered);
                        }
                    } else if (cell instanceof List<?> cellList && state.lastCtx != null
                            && cellList.stream().anyMatch(UINode.class::isInstance)) {
                        for (Object item : cellList) {
                            if (item instanceof UINode uiCell) {
                                Node rendered = state.lastCtx.render(uiCell);
                                if (rendered != null) {
                                    if (rendered instanceof Region r) r.setMinWidth(Region.USE_PREF_SIZE);
                                    content.add(rendered);
                                }
                            }
                        }
                    } else {
                        // As the reference prints a cell: String(cell ?? ""), whatever the column type.
                        String text = cell == null ? "" : ComponentSupport.jsText(cell);
                        Label l = slot.label();
                        if (!text.equals(l.getText())) l.setText(text);
                        AccessibilitySupport.setAccessibleText(l,
                                col.label().isBlank() ? text : col.label() + ": " + text);
                        ComponentSupport.setStyleFlag(l, "openui-table-cell-number", isNum);
                        l.setMinWidth(isNum ? Region.USE_PREF_SIZE : Region.USE_COMPUTED_SIZE);
                        l.setAlignment(isNum ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                        l.setWrapText(!isNum);
                        content.add(l);
                    }
                    ComponentSupport.reconcileNodes(cellWrap.getChildren(), content);
                    GridPane.setConstraints(cellWrap, ci, gridRow);
                    children.add(cellWrap);
                }
            }
        }
        ComponentSupport.reconcileNodes(grid.getChildren(), children);

        updatePager(state, totalPages, totalRows, cols);
        state.rendered = page;
    }

    private void updatePager(TableState state, int totalPages, int totalRows, List<ColDef> cols) {
        state.lastTotalPages = totalPages;
        state.lastTotalRows = totalRows;
        if (!cols.isEmpty()) {
            List<String> colNames = new ArrayList<>(cols.size());
            for (ColDef col : cols) {
                if (!col.label().isBlank()) colNames.add(col.label());
            }
            String colsSummary = colNames.isEmpty() ? "" : ": " + String.join(", ", colNames);
            AccessibilitySupport.setAccessibleText(state.grid,
                    "Table with " + cols.size() + " columns and " + totalRows + " rows" + colsSummary);
        }
        boolean showPager = totalPages > 1;
        if (state.pager.isVisible() != showPager) state.pager.setVisible(showPager);
        if (state.pager.isManaged() != showPager) state.pager.setManaged(showPager);
        if (showPager) {
            String pageDesc = "Page " + (state.currentPage + 1) + " of " + totalPages;
            String pageText = (state.currentPage + 1) + " / " + totalPages;
            if (!pageText.equals(state.pageInfo.getText())) state.pageInfo.setText(pageText);
            AccessibilitySupport.setAccessibleText(state.pageInfo, pageDesc);
            AccessibilitySupport.setAccessibleHelp(state.prevBtn, pageDesc);
            AccessibilitySupport.setAccessibleHelp(state.nextBtn, pageDesc);
            state.prevBtn.setDisable(state.currentPage <= 0);
            state.nextBtn.setDisable(state.currentPage >= totalPages - 1);
        }
    }

    /** The band an empty table keeps for its body. It has no text: the model wrote none. */
    private HBox emptyRow(TableState state) {
        if (state.emptyRow == null) {
            state.emptyLabel = new Label();
            state.emptyLabel.getStyleClass().add("openui-table-empty");
            state.emptyRow = new HBox(state.emptyLabel);
            state.emptyRow.setAlignment(Pos.CENTER);
            GridPane.setHgrow(state.emptyRow, Priority.ALWAYS);
        }
        return state.emptyRow;
    }
}
