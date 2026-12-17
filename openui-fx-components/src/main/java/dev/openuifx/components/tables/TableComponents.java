package dev.openuifx.components.tables;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.IconGlyphs;
import dev.openuifx.components.support.PlotterMotion;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.CacheHint;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Table components (3): Table, Col, EditableTable.
 */
public final class TableComponents {

    private static final int PAGE_SIZE = 10;

    private TableComponents() {}

    public static void register(ComponentRegistry registry) {
        registry.register("Table", new TableComponent());
        registry.register("Col", new ColComponent());
        registry.register("EditableTable", new EditableTableComponent());
    }

    // ── 31. Table & 32. Col ──────────────────────────────────────────────────

    private record ColDef(String label, List<Object> data, String type) {}

    private record Page(int index, List<ColDef> columns, boolean streaming, Locale numberLocale) {}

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

    public static final class TableComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox wrapper = new VBox(8);
            wrapper.getStyleClass().add("openui-table-wrapper");

            TableState state = new TableState();
            state.grid.getStyleClass().add("openui-table-grid");
            state.grid.setMaxWidth(Double.MAX_VALUE);
            state.grid.setAccessibleRole(AccessibleRole.TABLE_VIEW);

            state.prevBtn.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-btn-small");
            state.prevBtn.setAccessibleText("Previous page");
            Node prevIcon = IconGlyphs.createIcon("chevron-left", null, 14);
            AccessibilitySupport.markDecorative(prevIcon);
            state.prevBtn.setGraphic(prevIcon);
            state.prevBtn.setOnAction(e -> {
                if (state.currentPage > 0) {
                    state.currentPage--;
                    renderPage(state);
                }
            });

            state.nextBtn.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-btn-small");
            state.nextBtn.setAccessibleText("Next page");
            Node nextIcon = IconGlyphs.createIcon("chevron-right", null, 14);
            AccessibilitySupport.markDecorative(nextIcon);
            state.nextBtn.setGraphic(nextIcon);
            state.nextBtn.setOnAction(e -> {
                int totalPages = totalPages(state.lastCols);
                if (state.currentPage < totalPages - 1) {
                    state.currentPage++;
                    renderPage(state);
                }
            });

            state.pageInfo.getStyleClass().add("openui-table-page-label");
            state.pager.getStyleClass().add("openui-table-pagination");
            state.pager.setAlignment(Pos.CENTER_RIGHT);
            state.pager.getChildren().addAll(state.prevBtn, state.pageInfo, state.nextBtn);

            wrapper.getChildren().addAll(state.grid, state.pager);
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

        private int rowCount(List<ColDef> cols) {
            int max = 0;
            for (ColDef c : cols) {
                max = Math.max(max, c.data().size());
            }
            return max;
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
            var page = new Page(state.currentPage, visible, streaming, Locale.getDefault(Locale.Category.FORMAT));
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
                AccessibilitySupport.setAccessibleText(grid, streaming ? "Table awaiting columns" : "Empty table");
                grid.getColumnConstraints().clear();
                HBox empty = emptyRow(state, streaming ? "[ AWAITING COLUMNS ]" : "[ NO COLUMNS ]");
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
            List<String> colNames = new ArrayList<>(cols.size());
            for (int c = 0; c < cols.size(); c++) {
                HeaderSlot header = state.headers.get(c);
                boolean isNum = "number".equalsIgnoreCase(cols.get(c).type());
                header.constraints.setMinWidth(isNum ? 88 : 72);
                constraints.add(header.constraints);

                String colLabel = cols.get(c).label();
                if (!colLabel.isBlank()) colNames.add(colLabel);
                Label hdr = header.label;
                String text = colLabel.toUpperCase(Locale.ROOT);
                if (!text.equals(hdr.getText())) hdr.setText(text);
                AccessibilitySupport.setAccessibleText(hdr, colLabel);
                hdr.setAlignment(isNum ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                hdr.setTextAlignment(isNum ? javafx.scene.text.TextAlignment.RIGHT : javafx.scene.text.TextAlignment.LEFT);
                header.wrap.setAlignment(isNum ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                GridPane.setConstraints(header.wrap, c, 0);
                children.add(header.wrap);
            }
            if (!grid.getColumnConstraints().equals(constraints)) grid.getColumnConstraints().setAll(constraints);

            String colsSummary = colNames.isEmpty() ? "" : ": " + String.join(", ", colNames);
            AccessibilitySupport.setAccessibleText(grid,
                    "Table with " + cols.size() + " columns and " + totalRows + " rows" + colsSummary);

            int pageRows = Math.max(0, end - start);
            while (state.cells.size() > pageRows) state.cells.remove(state.cells.size() - 1);
            if (totalRows == 0) {
                HBox empty = emptyRow(state, streaming ? "[ AWAITING ROWS ]" : "[ NO RECORDS ]");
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
                            String text = formatCell(cell, col.type());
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

        private HBox emptyRow(TableState state, String message) {
            if (state.emptyRow == null) {
                state.emptyLabel = new Label();
                state.emptyLabel.getStyleClass().add("openui-table-empty");
                state.emptyRow = new HBox(state.emptyLabel);
                state.emptyRow.setAlignment(Pos.CENTER);
                GridPane.setHgrow(state.emptyRow, Priority.ALWAYS);
            }
            if (!message.equals(state.emptyLabel.getText())) state.emptyLabel.setText(message);
            return state.emptyRow;
        }

        private String formatCell(Object cell, String type) {
            if (cell == null) return "";
            if ("number".equalsIgnoreCase(type)) {
                Double d = ComponentSupport.toDouble(cell);
                if (d != null) return ComponentSupport.formatNumber(d);
            }
            return String.valueOf(cell);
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

    // ── 33. EditableTable ────────────────────────────────────────────────────

    private record EditCol(String type, String key, String header, Double width, List<SelectOpt> options) {}
    private record SelectOpt(String value, String label) {}

    private static final class EditableTableState {
        String name = "";
        List<EditCol> columns = List.of();
        final List<Map<String, Object>> rows = new ArrayList<>();
        boolean userEdited = false;
        RenderContext lastCtx;
        final GridPane grid = new GridPane();
        final Label statusLbl = new Label();
        Button addRowBtn;
        Button saveBtn;
    }

    public static final class EditableTableComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox wrapper = new VBox(10);
            wrapper.getStyleClass().add("openui-table-wrapper");

            EditableTableState state = new EditableTableState();
            state.grid.getStyleClass().add("openui-table-grid");
            state.grid.setMaxWidth(Double.MAX_VALUE);
            state.grid.setAccessibleRole(AccessibleRole.TABLE_VIEW);

            Button addRowBtn = new Button("+ Add Row");
            addRowBtn.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-btn-small");
            addRowBtn.setAccessibleText("Add row");
            state.addRowBtn = addRowBtn;
            addRowBtn.setOnAction(e -> {
                state.userEdited = true;
                List<Object> emptyVals = new ArrayList<>();
                for (int i = 0; i < state.columns.size(); i++) emptyVals.add("");
                Map<String, Object> newRow = new LinkedHashMap<>();
                newRow.put("id", "row-" + (state.rows.size() + 1));
                newRow.put("values", emptyVals);
                state.rows.add(newRow);
                syncToForm(state);
                rebuildGrid(state);
            });

            Button saveBtn = new Button("Save Changes");
            saveBtn.getStyleClass().addAll("openui-btn", "openui-btn-primary", "openui-btn-small");
            saveBtn.setAccessibleText("Save changes");
            state.saveBtn = saveBtn;
            saveBtn.setOnAction(e -> {
                syncToForm(state);
                state.statusLbl.setText("Saved " + state.rows.size() + " rows");
            });

            state.statusLbl.getStyleClass().add("openui-form-hint");
            Region spacer = new Region();
            AccessibilitySupport.markDecorative(spacer);
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox footer = new HBox(8, addRowBtn, state.statusLbl, spacer, saveBtn);
            footer.setAlignment(Pos.CENTER_LEFT);

            wrapper.getChildren().addAll(state.grid, footer);
            wrapper.getProperties().put("openui.editable.state", state);
            update(wrapper, node, ctx);
            PlotterMotion.animateEntrance(wrapper, ctx);
            return wrapper;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox wrapper)) return false;
            if (!(wrapper.getProperties().get("openui.editable.state") instanceof EditableTableState state)) return false;

            state.lastCtx = ctx;
            state.name = ComponentSupport.str(node.props(), "name", "editable-table");
            ComponentSupport.registerFormField(node.props(), state.name, ctx);
            state.addRowBtn.setDisable(ctx != null && ctx.isStreaming());
            state.saveBtn.setDisable(ctx != null && ctx.isStreaming());
            String readableName = AccessibilitySupport.humanizeName(state.name);
            AccessibilitySupport.setAccessibleText(state.addRowBtn,
                    readableName.isBlank() ? "Add row" : "Add row to " + readableName);
            AccessibilitySupport.setAccessibleText(state.saveBtn,
                    readableName.isBlank() ? "Save changes" : "Save changes to " + readableName);

            List<EditCol> cols = new ArrayList<>();
            for (Object colObj : node.props().list("columns")) {
                Map<String, Object> m = ComponentSupport.asMap(colObj);
                List<SelectOpt> opts = new ArrayList<>();
                for (Object optObj : ComponentSupport.asList(m.get("options"))) {
                    Map<String, Object> om = ComponentSupport.asMap(optObj);
                    if (!om.isEmpty()) {
                        opts.add(new SelectOpt(
                                ComponentSupport.mapStr(om, "value", ""),
                                ComponentSupport.mapStr(om, "label", ComponentSupport.mapStr(om, "value", ""))
                        ));
                    }
                }
                cols.add(new EditCol(
                        ComponentSupport.mapStr(m, "type", "text"),
                        ComponentSupport.mapStr(m, "key", "col"),
                        ComponentSupport.mapStr(m, "header", ""),
                        ComponentSupport.toDouble(m.get("width")),
                        opts
                ));
            }

            boolean columnsChanged = !Objects.equals(state.columns, cols);
            state.columns = cols;

            if (!state.userEdited) {
                List<Map<String, Object>> incoming = new ArrayList<>();
                for (Object rowObj : node.props().list("data")) {
                    Map<String, Object> m = ComponentSupport.asMap(rowObj);
                    Map<String, Object> copy = new LinkedHashMap<>();
                    copy.put("id", ComponentSupport.mapStr(m, "id", "row-" + incoming.size()));
                    copy.put("values", new ArrayList<>(ComponentSupport.asList(m.get("values"))));
                    incoming.add(copy);
                }
                if (columnsChanged || !Objects.equals(state.rows, incoming)) {
                    state.rows.clear();
                    state.rows.addAll(incoming);
                    rebuildGrid(state);
                }
            } else if (columnsChanged) {
                rebuildGrid(state);
            }

            ComponentSupport.applyStreamingState(wrapper, ctx);
            return true;
        }

        private void syncToForm(EditableTableState state) {
            if (state.lastCtx != null && state.lastCtx.form() != null && !state.name.isBlank()) {
                state.lastCtx.form().setValue(state.name, new ArrayList<>(state.rows));
            }
        }

        @SuppressWarnings("unchecked")
        private void rebuildGrid(EditableTableState state) {
            GridPane grid = state.grid;
            grid.getChildren().clear();
            grid.getColumnConstraints().clear();

            for (int c = 0; c < state.columns.size(); c++) {
                EditCol col = state.columns.get(c);
                ColumnConstraints cc = new ColumnConstraints();
                cc.setHgrow(Priority.ALWAYS);
                cc.setMinWidth(col.width() != null ? col.width() : 100);
                if (col.width() != null && col.width() > 0) {
                    cc.setPrefWidth(col.width());
                }
                cc.setFillWidth(true);
                grid.getColumnConstraints().add(cc);

                Label hdr = new Label(col.header().toUpperCase(Locale.ROOT));
                hdr.getStyleClass().add("openui-table-header-cell");
                hdr.setAccessibleRole(AccessibleRole.TABLE_COLUMN);
                AccessibilitySupport.setAccessibleText(hdr,
                        AccessibilitySupport.firstNonBlank(col.header(), AccessibilitySupport.humanizeName(col.key()), "Column " + (c + 1)));
                hdr.setMaxWidth(Double.MAX_VALUE);
                HBox wrap = new HBox(hdr);
                wrap.getStyleClass().add("openui-table-header-row");
                HBox.setHgrow(hdr, Priority.ALWAYS);
                grid.add(wrap, c, 0);
            }
            String tableLabel = AccessibilitySupport.firstNonBlank(AccessibilitySupport.humanizeName(state.name), "Editable table");
            AccessibilitySupport.setAccessibleText(grid,
                    tableLabel + ", " + state.columns.size() + " columns, " + state.rows.size() + " rows");

            for (int r = 0; r < state.rows.size(); r++) {
                final int rowIdx = r;
                boolean isLastRow = (r == state.rows.size() - 1);
                Map<String, Object> rowMap = state.rows.get(r);
                List<Object> vals = (List<Object>) rowMap.computeIfAbsent("values", k -> new ArrayList<>());
                while (vals.size() < state.columns.size()) vals.add("");

                for (int c = 0; c < state.columns.size(); c++) {
                    final int colIdx = c;
                    EditCol col = state.columns.get(c);
                    Object rawCell = vals.get(c);
                    String currentVal = formatEditableValue(rawCell, col.type());

                    Node editor = buildEditor(col, rowIdx, colIdx, currentVal, state, nextVal -> {
                        state.userEdited = true;
                        vals.set(colIdx, nextVal);
                        syncToForm(state);
                    });

                    HBox cell = new HBox(editor);
                    cell.getStyleClass().add("openui-table-row");
                    if (isLastRow) cell.getStyleClass().add("openui-table-row-last");
                    cell.setPadding(new Insets(6, 12, 6, 12));
                    HBox.setHgrow(editor, Priority.ALWAYS);
                    grid.add(cell, c, rowIdx + 1);
                }
            }
        }

        private String formatEditableValue(Object raw, String type) {
            if (raw == null) return "";
            if ("number".equalsIgnoreCase(type)) {
                Double d = ComponentSupport.toDouble(raw);
                if (d != null) {
                    if (d == Math.rint(d) && Math.abs(d) < 1e12) {
                        return Long.toString(d.longValue());
                    }
                    return String.valueOf(d);
                }
            }
            return String.valueOf(raw);
        }

        private Node buildEditor(EditCol col, int rowIdx, int colIdx, String initial,
                                 EditableTableState state, java.util.function.Consumer<Object> onChange) {
            String colName = AccessibilitySupport.firstNonBlank(
                    col.header(), AccessibilitySupport.humanizeName(col.key()), "Column " + (colIdx + 1));
            String cellName = colName + ", row " + (rowIdx + 1);
            return switch (col.type().toLowerCase(Locale.ROOT)) {
                case "select" -> {
                    ComboBox<SelectOpt> cb = new ComboBox<>();
                    cb.getStyleClass().add("openui-select");
                    cb.setMaxWidth(Double.MAX_VALUE);
                    AccessibilitySupport.setAccessibleText(cb, cellName);
                    cb.setCellFactory(lv -> new ListCell<>() {
                        @Override protected void updateItem(SelectOpt item, boolean empty) {
                            super.updateItem(item, empty);
                            setText(empty || item == null ? null : item.label());
                        }
                    });
                    cb.setButtonCell(new ListCell<>() {
                        @Override protected void updateItem(SelectOpt item, boolean empty) {
                            super.updateItem(item, empty);
                            setText(empty || item == null ? null : item.label());
                        }
                    });
                    cb.getItems().addAll(col.options());
                    if (!initial.isEmpty()) {
                        col.options().stream()
                                .filter(o -> o.value().equals(initial))
                                .findFirst()
                                .ifPresent(cb::setValue);
                    }
                    cb.valueProperty().addListener((obs, o, n) -> onChange.accept(n == null ? "" : n.value()));
                    yield cb;
                }
                case "date-single" -> {
                    DatePicker dp = new DatePicker();
                    dp.getStyleClass().add("openui-datepicker");
                    dp.setMaxWidth(Double.MAX_VALUE);
                    AccessibilitySupport.setAccessibleText(dp, cellName);
                    AccessibilitySupport.setAccessibleText(dp.getEditor(), cellName);
                    try {
                        if (!initial.isBlank()) dp.setValue(LocalDate.parse(initial.trim()));
                    } catch (Exception ignored) {}
                    dp.valueProperty().addListener((obs, o, n) -> onChange.accept(n == null ? "" : n.toString()));
                    yield dp;
                }
                case "number" -> {
                    TextField tf = new TextField(initial);
                    tf.getStyleClass().addAll("openui-input", "openui-inline-number");
                    AccessibilitySupport.setAccessibleText(tf, cellName);
                    AccessibilitySupport.setAccessibleHelp(tf, "Numeric value");
                    tf.textProperty().addListener((obs, o, n) -> {
                        Double d = ComponentSupport.toDouble(n);
                        onChange.accept(d != null ? d : n);
                    });
                    yield tf;
                }
                case "url" -> {
                    TextField tf = new TextField(initial);
                    tf.getStyleClass().addAll("openui-input", "openui-input-url");
                    tf.setPromptText("https://...");
                    AccessibilitySupport.setAccessibleText(tf, cellName);
                    AccessibilitySupport.setAccessibleHelp(tf, "URL");
                    HBox.setHgrow(tf, Priority.ALWAYS);

                    Button openBtn = new Button();
                    openBtn.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-btn-extra-small", "openui-url-open-btn");
                    Node linkIcon = IconGlyphs.createIcon("external-link", null, 13);
                    AccessibilitySupport.markDecorative(linkIcon);
                    openBtn.setGraphic(linkIcon);
                    AccessibilitySupport.setAccessibleText(openBtn, "Open URL for " + cellName);

                    Runnable syncUrlState = () -> {
                        String val = tf.getText() == null ? "" : tf.getText().trim();
                        boolean allowed = !val.isEmpty() && state.lastCtx != null && state.lastCtx.allowsUrl(val);
                        ComponentSupport.setStyleFlag(tf, "openui-input-error", !val.isEmpty() && !allowed);
                        openBtn.setDisable(!allowed || (state.lastCtx != null && state.lastCtx.isStreaming()));
                    };
                    syncUrlState.run();
                    tf.textProperty().addListener((obs, o, n) -> {
                        syncUrlState.run();
                        onChange.accept(n);
                    });
                    openBtn.setOnAction(e -> {
                        String val = tf.getText() == null ? "" : tf.getText().trim();
                        if (state.lastCtx != null && !state.lastCtx.isStreaming() && state.lastCtx.allowsUrl(val)) {
                            state.lastCtx.openUrl(val);
                        }
                    });

                    HBox urlBox = new HBox(4, tf, openBtn);
                    urlBox.setAlignment(Pos.CENTER_LEFT);
                    yield urlBox;
                }
                default -> {
                    TextField tf = new TextField(initial);
                    tf.getStyleClass().add("openui-input");
                    AccessibilitySupport.setAccessibleText(tf, cellName);
                    tf.textProperty().addListener((obs, o, n) -> onChange.accept(n));
                    yield tf;
                }
            };
        }
    }
}
