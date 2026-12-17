package dev.openuifx.components.matrix;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;

import java.util.List;

import static dev.openuifx.components.matrix.Checks.*;
import static dev.openuifx.components.matrix.Matrix.q;
import static org.junit.jupiter.api.Assertions.*;

/** Table, Col and EditableTable with its nested column and row fields. */
final class TableCases {
    private TableCases() {}

    static List<Label> headers(Node n) {
        return Rig.styled(n, "openui-table-header-cell").stream().map(Label.class::cast).toList();
    }

    static List<Label> cells(Node n) {
        return Rig.styled(n, "openui-table-cell").stream().map(Label.class::cast).toList();
    }

    static GridPane grid(Node n) {
        return (GridPane) Rig.styledOne(n, "openui-table-grid");
    }

    static List<TextField> fields(Node n) {
        return Rig.all(grid(n), TextField.class).stream()
                .filter(f -> !(f.getParent() instanceof javafx.scene.control.ComboBoxBase<?>))
                .filter(f -> f.getStyleClass().contains("openui-input")).toList();
    }

    static List<Matrix.Fixture> fixtures() {
        var table = new Matrix.Fixture("Table", false)
                .arg("columns", "[Col(\"City\", [\"Oslo\", \"Rome\"]), Col(\"Temp\", [4, 18], \"number\")]");
        table.prop("columns")
                .is("[Col(\"City\", [\"Oslo\", \"Rome\"]), Col(\"Temp\", [4, 18], \"number\")]", (n, r) -> {
                    assertEquals(List.of("City", "Temp"), headers(n).stream().map(Label::getText).toList());
                    assertEquals(4, cells(n).size());
                    assertEquals("Table with 2 columns and 2 rows: City, Temp", grid(n).getAccessibleText());
                })
                .is("[Col(\"City\", [\"Oslo\", \"Rome\", \"Kyiv\"])]", (n, r) -> {
                    assertEquals(1, headers(n).size());
                    assertEquals(3, cells(n).size());
                });

        var col = new Matrix.Fixture("Col", false).arg("label", q("City")).arg("data", "[\"Oslo\", \"Rome\"]")
                .wrap(call -> "Table([" + call + ", Col(\"Note\", [\"a\", \"b\"])])");
        col.prop("label")
                .is(q("City"), (n, r) -> {
                    assertEquals("City", headers(n).get(0).getText());
                    accessibleText(headers(n).get(0), "City");
                    accessibleText(cells(n).get(0), "City: Oslo");
                })
                .is(q("Town"), (n, r) -> accessibleText(cells(n).get(0), "Town: Oslo"));
        col.prop("data")
                .is("[\"Oslo\", \"Rome\"]", (n, r) -> assertEquals("Oslo", cells(n).get(0).getText()))
                .is("12 rows, paged", "[\"a\", \"b\", \"c\", \"d\", \"e\", \"f\", \"g\", \"h\", \"i\", \"j\", \"k\", \"l\"]", (n, r) -> {
                    assertEquals("1 / 2", labelText(n, "openui-table-page-label"));
                    Button next = Rig.all(n, Button.class).stream().filter(b -> "Next page".equals(b.getAccessibleText())).findFirst().orElseThrow();
                    next.fire();
                    r.settle();
                    assertEquals("2 / 2", labelText(n, "openui-table-page-label"));
                    textShows(grid(n), "k");
                    Button prev = Rig.all(n, Button.class).stream().filter(b -> "Previous page".equals(b.getAccessibleText())).findFirst().orElseThrow();
                    prev.fire();
                    r.settle();
                })
                .is("[Tag(\"Open\"), Tag(\"Shut\")]", (n, r) -> assertEquals(2, count(grid(n), "openui-tag")));
        col.enums("type", v -> (n, r) -> {
            Label first = cells(n).get(0);
            assertEquals(v.equals("number"), first.getStyleClass().contains("openui-table-cell-number"));
            assertEquals(v.equals("action"), first.getParent().getStyleClass().contains("openui-table-cell-action"));
        });

        String columns = "[{type: \"text\", key: \"name\", header: \"Name\"}, {type: \"number\", key: \"qty\", header: \"Qty\", width: 120}]";
        String data = "[{id: \"r1\", values: [\"Tent\", 2]}, {id: \"r2\", values: [\"Stove\", 1]}]";
        var editable = new Matrix.Fixture("EditableTable", false).arg("name", q("gear")).arg("columns", columns).arg("data", data)
                .wrap(call -> "Form(\"trip\", Buttons([Button(\"Send\")]), [FormControl(\"Gear\", Input(\"note\")), " + call + "])");
        editable.prop("name")
                .is(q("gear"), (n, r) -> {
                    accessibleText(FormCases.button(n, "+ Add Row"), "Add row to gear");
                    fields(n).get(0).setText("Tarp");
                    r.settle();
                    String payload = save(n, r);
                    assertTrue(payload.contains("gear") && payload.contains("Tarp"), payload);
                    fields(n).get(0).setText("Tent");
                    r.settle();
                })
                .is(q("kit"), (n, r) -> assertTrue(save(n, r).contains("kit")));
        editable.prop("columns")
                .is(columns, (n, r) -> assertEquals(List.of("Name", "Qty"), headers(n).stream().map(Label::getText).toList()))
                .is("[{type: \"text\", key: \"name\", header: \"Name\"}]", (n, r) -> assertEquals(1, headers(n).size()));
        editable.prop("columns[].type").via("columns")
                .is("text", "[{type: \"text\", key: \"name\", header: \"Name\"}]", (n, r) -> assertEquals(2, fields(n).size()))
                .is("number", "[{type: \"number\", key: \"name\", header: \"Name\"}]",
                        (n, r) -> hasClass(fields(n).get(0), "openui-inline-number"))
                .is("date-single", "[{type: \"date-single\", key: \"name\", header: \"Name\"}]",
                        (n, r) -> assertEquals(2, Rig.all(grid(n), DatePicker.class).size()))
                .is("select", "[{type: \"select\", key: \"name\", header: \"Name\", options: [{value: \"Tent\", label: \"Tent\"}]}]",
                        (n, r) -> assertEquals(2, Rig.all(grid(n), ComboBox.class).size()))
                .is("url", "[{type: \"url\", key: \"name\", header: \"Name\"}]", (n, r) -> {
                    hasClass(fields(n).get(0), "openui-input-url");
                    assertEquals(2, count(grid(n), "openui-url-open-btn"));
                });
        editable.prop("columns[].key").via("columns")
                .is("[{type: \"text\", key: \"name\", header: \"Name\"}]", (n, r) -> accessibleText(headers(n).get(0), "Name"))
                .is("names an unlabeled column", "[{type: \"text\", key: \"item_name\"}]",
                        (n, r) -> accessibleText(headers(n).get(0), "item name"));
        editable.prop("columns[].header").via("columns")
                .is("[{type: \"text\", key: \"name\", header: \"Name\"}]", (n, r) -> {
                    assertEquals("Name", headers(n).get(0).getText());
                    assertTrue(fields(n).get(0).getAccessibleText().startsWith("Name"), fields(n).get(0).getAccessibleText());
                })
                .is("[{type: \"text\", key: \"name\", header: \"Item\"}]", (n, r) -> assertEquals("Item", headers(n).get(0).getText()));
        editable.prop("columns[].width").via("columns")
                .is("[{type: \"text\", key: \"name\", header: \"Name\", width: 220}]", (n, r) -> {
                    ColumnConstraints cc = grid(n).getColumnConstraints().get(0);
                    assertEquals(220, cc.getPrefWidth());
                })
                .is("[{type: \"text\", key: \"name\", header: \"Name\"}]",
                        (n, r) -> assertEquals(100, grid(n).getColumnConstraints().get(0).getMinWidth()));
        editable.prop("columns[].options").via("columns")
                .is("[{type: \"select\", key: \"name\", header: \"Name\", options: [{value: \"Tent\", label: \"Tent\"}, {value: \"Tarp\", label: \"Tarp\"}]}]",
                        (n, r) -> assertEquals(2, Rig.first(grid(n), ComboBox.class).getItems().size()))
                .is("[{type: \"select\", key: \"name\", header: \"Name\", options: [{value: \"Tent\", label: \"Tent\"}]}]",
                        (n, r) -> assertEquals(1, Rig.first(grid(n), ComboBox.class).getItems().size()));
        editable.prop("columns[].options[].value").via("columns")
                .is("[{type: \"select\", key: \"name\", header: \"Name\", options: [{value: \"Tent\", label: \"Shelter\"}]}]",
                        (n, r) -> textShows(grid(n), "Shelter"))
                .is("[{type: \"select\", key: \"name\", header: \"Name\", options: [{value: \"Other\", label: \"Shelter\"}]}]",
                        (n, r) -> textHides(grid(n), "Shelter"));
        editable.prop("columns[].options[].label").via("columns")
                .is("[{type: \"select\", key: \"name\", header: \"Name\", options: [{value: \"Tent\", label: \"Shelter\"}]}]",
                        (n, r) -> textShows(grid(n), "Shelter"))
                .is("[{type: \"select\", key: \"name\", header: \"Name\", options: [{value: \"Tent\", label: \"Canvas\"}]}]",
                        (n, r) -> textShows(grid(n), "Canvas"));
        editable.prop("data")
                .is(data, (n, r) -> {
                    assertEquals(List.of("Tent", "2", "Stove", "1"), fields(n).stream().map(TextField::getText).toList());
                    assertEquals("gear, 2 columns, 2 rows", grid(n).getAccessibleText());
                })
                .is("[{id: \"r1\", values: [\"Tent\", 2]}]", (n, r) -> assertEquals(2, fields(n).size()));
        editable.prop("data[].id").via("data")
                .is("[{id: \"r1\", values: [\"Tent\", 2]}, {id: \"r2\", values: [\"Stove\", 1]}]", (n, r) -> {
                    String payload = save(n, r);
                    assertTrue(payload.contains("id=r1") && payload.contains("id=r2"), payload);
                })
                .is("[{id: \"a\", values: [\"Tent\", 2]}, {id: \"b\", values: [\"Stove\", 1]}]",
                        (n, r) -> assertTrue(save(n, r).contains("id=a"), save(n, r)));
        editable.prop("data[].values").via("data")
                .is("[{id: \"r1\", values: [\"Tent\", 2]}]", (n, r) -> assertEquals("2", fields(n).get(1).getText()))
                .is("[{id: \"r1\", values: [\"Tent\", 2.5]}]", (n, r) -> assertEquals("2.5", fields(n).get(1).getText()));
        return List.of(table, col, editable);
    }

    /** Save Changes sends that message with the table's rows; returns the form state it carried. */
    static String save(Node n, Rig r) {
        r.actions.clear();
        FormCases.button(n, "Save Changes").fire();
        r.settle();
        assertEquals("Save Changes", FormCases.last(r).humanFriendlyMessage());
        return String.valueOf(FormCases.last(r).formState());
    }
}
