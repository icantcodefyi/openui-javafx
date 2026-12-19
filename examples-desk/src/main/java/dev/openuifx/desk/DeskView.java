package dev.openuifx.desk;

import dev.openuifx.OpenUIView;
import java.util.Map;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * The whole window: the host's expense table on the left, the assistant on the right.
 *
 * <p>Everything that connects the two is in the constructor and {@link #ask}:
 * <ul>
 *   <li>the answer reads and changes the ledger through {@code Query} and {@code Mutation}
 *       (see {@link Ledger#tools()});
 *   <li>{@code ExpenseChip} shows live ledger rows and selects them in the table;
 *   <li>the selected row goes into the answer as {@code $claim}, and a claim picked in the
 *       answer is selected in the table;
 *   <li>any ledger change bumps {@code $revision}, so queries in the answer fetch again.
 * </ul>
 */
public final class DeskView extends BorderPane {
    private final Ledger ledger;
    private final Assistant assistant;
    private final TableView<Expense> table;
    private final OpenUIView answer;
    private final TextField request = new TextField();
    private final Label status = new Label();
    private int revision;

    public DeskView(Ledger ledger, Assistant assistant) {
        this.ledger = ledger;
        this.assistant = assistant;
        table = table(ledger);
        answer = DeskLibrary.createView(ledger, this::reveal);

        // Buttons in the answer such as "Review pending claims" ask the next question.
        answer.addAssistantListener((message, context, form) -> ask(message));
        // A claim picked in the answer's form is selected in the table.
        answer.addStateListener(state -> {
            if (state.get("$claim") instanceof String id) ledger.find(id).ifPresent(this::reveal);
        });
        // Approving a row in the table refreshes every query in the answer that reads $revision.
        ledger.expenses().addListener((ListChangeListener<Expense>) change ->
                answer.setState(Map.of("$revision", (double) ++revision)));

        getStyleClass().add("desk");
        getStylesheets().add(DeskView.class.getResource("desk.css").toExternalForm());
        setCenter(ledgerPane());
        setRight(assistantPane());
    }

    /** Starts a new answer. The table's selection goes in as the answer's {@code $claim}. */
    public void ask(String text) {
        request.setText(text);
        status.setText("");
        answer.reset();
        Expense selected = table.getSelectionModel().getSelectedItem();
        answer.setState(selected == null
                ? Map.of("$revision", (double) revision)
                : Map.of("$revision", (double) revision, "$claim", selected.id()));
        assistant.ask(text, answer::push, answer::finish, status::setText);
    }

    public OpenUIView answer() { return answer; }

    public TableView<Expense> table() { return table; }

    private void reveal(Expense expense) {
        table.getSelectionModel().select(expense);
        table.scrollTo(expense);
    }

    private VBox ledgerPane() {
        var title = new Label("March expenses");
        title.getStyleClass().add("desk-title");
        var summary = new Label(ledger.summary());
        ledger.expenses().addListener((ListChangeListener<Expense>) change -> summary.setText(ledger.summary()));
        summary.getStyleClass().add("desk-muted");

        // A host-only action. The answer sees it through ExpenseChip and $revision.
        var approve = new Button("Approve selected");
        approve.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        approve.setOnAction(event -> table.getSelectionModel().getSelectedItem().statusProperty().set("Approved"));

        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var header = new HBox(12, new VBox(2, title, summary), spacer, approve);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(table, Priority.ALWAYS);
        var pane = new VBox(12, header, table);
        pane.getStyleClass().add("desk-ledger");
        return pane;
    }

    private VBox assistantPane() {
        var title = new Label("Assistant");
        title.getStyleClass().add("desk-title");

        request.setPromptText("Ask about these expenses");
        request.setOnAction(event -> ask(request.getText()));
        var send = new Button("Ask");
        send.setDefaultButton(true);
        send.setOnAction(event -> ask(request.getText()));
        HBox.setHgrow(request, Priority.ALWAYS);
        var input = new HBox(8, request, send);

        var suggestions = new HBox(12, suggestion("Review pending claims"), suggestion("Spend by category"));

        var scroll = new ScrollPane(answer);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("desk-answer");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        status.getStyleClass().add("desk-muted");
        status.setWrapText(true);
        var pane = new VBox(10, title, input, suggestions, status, scroll);
        pane.getStyleClass().add("desk-assistant");
        pane.setPrefWidth(470);
        return pane;
    }

    private Hyperlink suggestion(String text) {
        var link = new Hyperlink(text);
        link.setOnAction(event -> ask(text));
        return link;
    }

    private static TableView<Expense> table(Ledger ledger) {
        var table = new TableView<>(ledger.expenses());
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().add(column("Date", 64, e -> new ReadOnlyStringWrapper(e.date())));
        table.getColumns().add(column("Person", 110, e -> new ReadOnlyStringWrapper(e.person())));
        table.getColumns().add(column("Merchant", 130, e -> new ReadOnlyStringWrapper(e.merchant())));
        table.getColumns().add(column("Category", 90, e -> new ReadOnlyStringWrapper(e.category())));
        var amount = column("Amount", 90, e -> new ReadOnlyStringWrapper(Ledger.money(e.amount())));
        amount.setStyle("-fx-alignment: CENTER-RIGHT;");
        table.getColumns().add(amount);
        table.getColumns().add(column("Status", 80, Expense::statusProperty));
        table.getColumns().add(column("Note", 160, Expense::noteProperty));
        return table;
    }

    private static TableColumn<Expense, String> column(String name, double width,
                                                       Function<Expense, ObservableValue<String>> value) {
        var column = new TableColumn<Expense, String>(name);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> value.apply(cell.getValue()));
        return column;
    }
}
