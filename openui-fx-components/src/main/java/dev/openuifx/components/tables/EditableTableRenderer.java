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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Renders {@code EditableTable}: a grid of editors bound to a form field, which keeps each cell's
 * editor and unsaved edits while rows stream in.
 */
final class EditableTableRenderer implements FxComponent {

    private record EditCol(String type, String key, String header, Double width, List<SelectOpt> options) {}
    private record SelectOpt(String value, String label) {}

    private static final class OptionCell extends ListCell<SelectOpt> {
        @Override protected void updateItem(SelectOpt item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : item.label());
        }
    }

    private record EditRow(String id, List<Object> values, boolean local) {}
    // Disambiguate unkeyed columns and temporarily duplicated IDs in a streaming prefix.
    private record Key(String value, int occurrence) {
        static Key next(String value, Map<String, Integer> counts) {
            return new Key(value, counts.merge(value, 1, Integer::sum));
        }
    }
    private record CellKey(Key row, Key column) {}

    private static final class EditableCell {
        final HBox box = new HBox();
        String type;
        List<Object> values;
        int column;
        boolean dirty;
        boolean syncing;

        EditableCell() {
            box.getStyleClass().add("openui-table-row");
            box.setPadding(new Insets(6, 12, 6, 12));
        }
    }

    private static final class EditableTableState {
        String name = "";
        List<EditCol> columns = List.of();
        List<EditRow> rows = new ArrayList<>();
        final Map<CellKey, EditableCell> cells = new HashMap<>();
        Object formSnapshot;
        boolean wasStreaming;
        List<Key> rowKeys = List.of();
        List<Key> columnKeys = List.of();
        RenderContext lastCtx;
        final GridPane grid = new GridPane();
        final Label statusLbl = new Label();
        Button addRowBtn;
        Button saveBtn;
    }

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
            Set<String> ids = new HashSet<>();
            for (EditRow row : state.rows) ids.add(row.id());
            int next = state.rows.size() + 1;
            while (ids.contains("row-" + next)) next++;
            state.rows.add(new EditRow("row-" + next, new ArrayList<>(), true));
            reconcileCells(state, Map.of());
            syncToForm(state);
        });

        Button saveBtn = new Button("Save Changes");
        saveBtn.getStyleClass().addAll("openui-btn", "openui-btn-primary", "openui-btn-small");
        saveBtn.setAccessibleText("Save changes");
        state.saveBtn = saveBtn;
        saveBtn.setOnAction(e -> {
            syncToForm(state);
            state.statusLbl.setText("Saved " + state.rows.size() + " rows");
            // Upstream sends "Save Changes" with the table's rows in the form state.
            if (state.lastCtx != null && !state.lastCtx.isStreaming()) state.lastCtx.sendMessage("Save Changes");
        });

        state.statusLbl.getStyleClass().add("openui-form-hint");
        Region spacer = new Region();
        AccessibilitySupport.markDecorative(spacer);
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(8, addRowBtn, state.statusLbl, spacer, saveBtn);
        footer.setAlignment(Pos.CENTER_LEFT);

        wrapper.getChildren().addAll(new SidewaysScroller(state.grid), footer);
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
        boolean streaming = ctx != null && ctx.isStreaming();
        state.addRowBtn.setDisable(streaming);
        state.saveBtn.setDisable(streaming);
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
                    // The parser supplies "default" for an omitted key only after finish().
                    ComponentSupport.mapStr(m, "key", "default"),
                    ComponentSupport.mapStr(m, "header", ""),
                    ComponentSupport.toDouble(m.get("width")),
                    opts
            ));
        }

        if (!state.columns.equals(cols)) {
            state.columns = cols;
            updateHeaders(state);
        }

        List<EditRow> incoming = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Object rowObj : node.props().list("data")) {
            Map<String, Object> m = ComponentSupport.asMap(rowObj);
            String id = ComponentSupport.mapStr(m, "id", "row-" + incoming.size());
            ids.add(id);
            incoming.add(new EditRow(id, new ArrayList<>(ComponentSupport.asList(m.get("values"))), false));
        }
        // Upstream owns row order and deletion, including edits on deleted rows.
        // Keep locally added rows at the end until the source includes their id.
        List<EditRow> previous = state.rows;
        Object snapshot = ctx == null || ctx.form() == null ? null : ctx.form().value(state.name);
        if (ctx != null) {
            var draft = ctx.resolveEdit(state.name, null, false, value -> value);
            if (draft != null) {
                snapshot = draft.value();
                if (draft.commit()) ctx.form().setValue(state.name, snapshot);
            }
        }
        boolean replaced = !Objects.equals(snapshot, state.formSnapshot);
        if (replaced) {
            state.formSnapshot = snapshot;
            state.cells.values().forEach(cell -> cell.dirty = false);
        }
        for (EditRow row : previous) {
            if (!replaced && row.local() && !ids.contains(row.id())) incoming.add(new EditRow(row.id(), new ArrayList<>(), true));
        }
        var restored = new HashMap<Key, List<Object>>();
        if (replaced && snapshot instanceof List<?> saved) {
            var counts = new HashMap<String, Integer>();
            for (Object item : saved) {
                var data = ComponentSupport.asMap(item);
                if (data.get("id") instanceof String id) {
                    restored.put(Key.next(id, counts), ComponentSupport.asList(data.get("values")));
                    if (!ids.contains(id)) incoming.add(new EditRow(id, new ArrayList<>(), true));
                }
            }
        }
        state.rows = incoming;
        reconcileCells(state, restored);
        if (!replaced && snapshot != null && !previous.equals(state.rows)) syncToForm(state);

        ComponentSupport.applyStreamingState(wrapper, ctx);
        return true;
    }

    private void syncToForm(EditableTableState state) {
        if (state.lastCtx != null && state.lastCtx.form() != null && !state.name.isBlank()) {
            var rows = state.rows.stream()
                    .map(row -> Map.of("id", row.id(), "values", new ArrayList<>(row.values()))).toList();
            if (state.lastCtx.isStreaming()) state.lastCtx.deferEdit(state.name, false, rows);
            else state.lastCtx.form().setValue(state.name, rows);
            state.formSnapshot = rows;
        }
    }

    private void updateHeaders(EditableTableState state) {
        GridPane grid = state.grid;
        grid.getChildren().removeIf(node -> GridPane.getRowIndex(node) == 0);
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

            Label hdr = new Label(col.header());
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
    }

    // Match an unfinished key by position only if it disappeared and the
    // replacement has no exact match. Settled keys still follow reorders.
    private Map<Key, Key> streamedKeys(List<Key> before, List<Key> after) {
        if (before.equals(after)) return Map.of();
        var oldKeys = new HashSet<>(before);
        var newKeys = new HashSet<>(after);
        var prior = new HashMap<Key, Key>();
        for (int i = 0; i < Math.min(before.size(), after.size()); i++) {
            if (!newKeys.contains(before.get(i)) && !oldKeys.contains(after.get(i))) {
                prior.put(after.get(i), before.get(i));
            }
        }
        return prior;
    }

    private void reconcileCells(EditableTableState state, Map<Key, List<Object>> restored) {
        GridPane grid = state.grid;
        String tableLabel = AccessibilitySupport.firstNonBlank(AccessibilitySupport.humanizeName(state.name), "Editable table");
        AccessibilitySupport.setAccessibleText(grid,
                tableLabel + ", " + state.columns.size() + " columns, " + state.rows.size() + " rows");

        Set<CellKey> live = new HashSet<>();
        var columnCounts = new HashMap<String, Integer>();
        var columnKeys = state.columns.stream().map(col -> Key.next(col.key(), columnCounts)).toList();
        var rowCounts = new HashMap<String, Integer>();
        var rowKeys = state.rows.stream().map(row -> Key.next(row.id(), rowCounts)).toList();
        Map<Key, Key> priorRows = state.wasStreaming ? streamedKeys(state.rowKeys, rowKeys) : Map.of();
        Map<Key, Key> priorCols = state.wasStreaming ? streamedKeys(state.columnKeys, columnKeys) : Map.of();
        state.wasStreaming = state.lastCtx != null && state.lastCtx.isStreaming();
        state.rowKeys = rowKeys;
        state.columnKeys = columnKeys;
        for (int r = 0; r < state.rows.size(); r++) {
            EditRow row = state.rows.get(r);
            Key rowKey = rowKeys.get(r);
            List<Object> saved = restored.getOrDefault(rowKey, List.of());
            while (row.values().size() < state.columns.size()) row.values().add("");

            for (int c = 0; c < state.columns.size(); c++) {
                CellKey key = new CellKey(rowKey, columnKeys.get(c));
                live.add(key);
                EditableCell cell = state.cells.get(key);
                if (cell == null) {
                    var prior = new CellKey(priorRows.getOrDefault(rowKey, rowKey),
                            priorCols.getOrDefault(key.column(), key.column()));
                    cell = state.cells.remove(prior);
                    if (cell == null) cell = new EditableCell();
                    state.cells.put(key, cell);
                }
                if (cell.dirty) row.values().set(c, cell.values.get(cell.column));
                boolean restore = c < saved.size() && !Objects.equals(saved.get(c), row.values().get(c));
                if (restore) row.values().set(c, saved.get(c));
                cell.values = row.values();
                cell.column = c;
                updateCell(state, cell, r);
                if (restore) cell.dirty = true;
            }
        }
        state.cells.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) return false;
            grid.getChildren().remove(entry.getValue().box);
            return true;
        });
    }

    private void updateCell(EditableTableState state, EditableCell cell, int row) {
        EditCol col = state.columns.get(cell.column);
        String type = col.type().toLowerCase(Locale.ROOT);
        String kind = switch (type) {
            case "select", "date-single", "number", "url" -> type;
            default -> "text";
        };
        boolean newEditor = !kind.equals(cell.type);
        if (newEditor) {
            cell.type = kind;
            Node editor = buildEditor(state, cell, next -> {
                if (cell.syncing) return;
                cell.dirty = true;
                cell.values.set(cell.column, next);
                syncToForm(state);
            });
            HBox.setHgrow(editor, Priority.ALWAYS);
            cell.box.getChildren().setAll(editor);
        }
        if (cell.box.getParent() == null) {
            state.grid.add(cell.box, cell.column, row + 1);
        } else {
            if (GridPane.getColumnIndex(cell.box) != cell.column) GridPane.setColumnIndex(cell.box, cell.column);
            if (GridPane.getRowIndex(cell.box) != row + 1) GridPane.setRowIndex(cell.box, row + 1);
        }
        ComponentSupport.setStyleFlag(cell.box, "openui-table-row-last", row == state.rows.size() - 1);
        String colName = AccessibilitySupport.firstNonBlank(
                col.header(), AccessibilitySupport.humanizeName(col.key()), "Column " + (cell.column + 1));
        cell.syncing = true;
        try {
            updateEditor(cell.box.getChildren().get(0), col, colName + ", row " + (row + 1),
                    formatEditableValue(cell.values.get(cell.column), col.type()), newEditor || !cell.dirty, state, cell);
        } finally {
            cell.syncing = false;
        }
    }

    private String formatEditableValue(Object raw, String type) {
        if (raw == null) return "";
        if ("number".equalsIgnoreCase(type)) {
            Double d = ComponentSupport.toDouble(raw);
            if (d != null) return ComponentSupport.jsText(d);
        }
        return ComponentSupport.jsText(raw);
    }

    @SuppressWarnings("unchecked")
    private void updateEditor(Node editor, EditCol col, String cellName, String value,
                              boolean patchText, EditableTableState state, EditableCell cell) {
        if (editor instanceof HBox urlBox) {
            TextField field = (TextField) urlBox.getChildren().get(0);
            Button button = (Button) urlBox.getChildren().get(1);
            AccessibilitySupport.setAccessibleText(button, "Open URL for " + cellName);
            syncUrlState(field, button, state, cell);
            editor = field;
        }
        AccessibilitySupport.setAccessibleText(editor, cellName);
        if (editor instanceof TextField field) {
            // Numeric input can have significant editing state (e.g. "1.") beyond its parsed value.
            // TextField drops control characters such as line breaks. Compare what it would
            // show, or every update resets the caret of a cell holding one.
            if (patchText && !Objects.equals(field.getText(), singleLine(value))) field.setText(value);
            if (state.lastCtx != null && field.getProperties().putIfAbsent("openui.selection", true) == null)
                state.lastCtx.trackSelection(field, cellName);
        } else if (editor instanceof ComboBox<?> combo) {
            ComboBox<SelectOpt> select = (ComboBox<SelectOpt>) combo;
            if (!select.getItems().equals(col.options())) select.getItems().setAll(col.options());
            SelectOpt option = col.options().stream().filter(o -> o.value().equals(value)).findFirst().orElse(null);
            if (!Objects.equals(select.getValue(), option)) select.setValue(option);
        } else if (editor instanceof DatePicker date) {
            AccessibilitySupport.setAccessibleText(date.getEditor(), cellName);
            LocalDate parsed = null;
            try {
                if (!value.isBlank()) parsed = LocalDate.parse(value.trim());
            } catch (java.time.format.DateTimeParseException ignored) {}
            if (!Objects.equals(date.getValue(), parsed)) date.setValue(parsed);
        }
    }

    private static String singleLine(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                var text = new StringBuilder(value.length());
                value.chars().filter(ch -> ch >= 0x20 && ch != 0x7F).forEach(ch -> text.append((char) ch));
                return text.toString();
            }
        }
        return value;
    }

    private void syncUrlState(TextField field, Button button, EditableTableState state, EditableCell cell) {
        String val = field.getText() == null ? "" : field.getText().trim();
        // TextField can copy the string. Check the original model value before trimming.
        Object raw = cell.values.get(cell.column);
        boolean truncated = raw instanceof String text && state.lastCtx.isTruncated(text);
        boolean allowed = !val.isEmpty() && !truncated && state.lastCtx.allowsUrl(val);
        ComponentSupport.setStyleFlag(field, "openui-input-error", !state.lastCtx.isStreaming() && !val.isEmpty() && !allowed);
        button.setDisable(!allowed || state.lastCtx.isStreaming());
    }

    private Node buildEditor(EditableTableState state, EditableCell cell, Consumer<Object> onChange) {
        return switch (cell.type) {
            case "select" -> {
                ComboBox<SelectOpt> cb = new ComboBox<>();
                cb.getStyleClass().add("openui-select");
                cb.setMaxWidth(Double.MAX_VALUE);
                cb.setCellFactory(lv -> new OptionCell());
                cb.setButtonCell(new OptionCell());
                cb.valueProperty().addListener((obs, o, n) -> onChange.accept(n == null ? "" : n.value()));
                yield cb;
            }
            case "date-single" -> {
                DatePicker dp = new DatePicker();
                dp.getStyleClass().add("openui-datepicker");
                dp.setMaxWidth(Double.MAX_VALUE);
                dp.valueProperty().addListener((obs, o, n) -> onChange.accept(n == null ? "" : n.toString()));
                yield dp;
            }
            case "number" -> {
                TextField tf = new TextField();
                tf.getStyleClass().addAll("openui-input", "openui-inline-number");
                AccessibilitySupport.setAccessibleHelp(tf, "Numeric value");
                tf.textProperty().addListener((obs, o, n) -> {
                    Double d = ComponentSupport.toDouble(n);
                    onChange.accept(d != null ? d : n);
                });
                // react-ui saves parseFloat of the edit on blur and then shows the number,
                // so " 12.5" or "012.5" reads 12.5 once the user leaves the cell. A modal moving
                // its scene to another window takes focus for a moment, which is no blur.
                tf.focusedProperty().addListener((obs, was, focused) -> {
                    if (focused || ComponentSupport.sceneMoving(tf)) return;
                    Double d = ComponentSupport.toDouble(tf.getText());
                    if (d == null || ComponentSupport.jsText(d).equals(tf.getText())) return;
                    cell.syncing = true;
                    try {
                        tf.setText(ComponentSupport.jsText(d));
                    } finally {
                        cell.syncing = false;
                    }
                });
                yield tf;
            }
            case "url" -> {
                TextField tf = new TextField();
                tf.getStyleClass().addAll("openui-input", "openui-input-url");
                tf.setPromptText("https://...");
                AccessibilitySupport.setAccessibleHelp(tf, "URL");
                HBox.setHgrow(tf, Priority.ALWAYS);

                Button openBtn = new Button();
                openBtn.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-btn-extra-small", "openui-url-open-btn");
                Node linkIcon = IconGlyphs.createIcon("external-link", null, 13);
                AccessibilitySupport.markDecorative(linkIcon);
                openBtn.setGraphic(linkIcon);
                tf.textProperty().addListener((obs, o, n) -> {
                    onChange.accept(n);
                    syncUrlState(tf, openBtn, state, cell);
                });
                openBtn.setOnAction(e -> {
                    String val = tf.getText() == null ? "" : tf.getText().trim();
                    if (!openBtn.isDisabled() && !state.lastCtx.isStreaming() && state.lastCtx.allowsUrl(val)) {
                        state.lastCtx.openUrl(val);
                    }
                });

                HBox urlBox = new HBox(4, tf, openBtn);
                urlBox.setAlignment(Pos.CENTER_LEFT);
                yield urlBox;
            }
            default -> {
                TextField tf = new TextField();
                tf.getStyleClass().add("openui-input");
                tf.textProperty().addListener((obs, o, n) -> onChange.accept(n));
                yield tf;
            }
        };
    }
}
