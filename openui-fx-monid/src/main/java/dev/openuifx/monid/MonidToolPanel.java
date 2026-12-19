package dev.openuifx.monid;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

/**
 * A native panel for any Monid endpoint: search with {@code /v1/discover} and pick from a table
 * sorted by price, fill a {@link MonidSchemaForm} built from {@code /v1/inspect}, see the exact
 * or estimated price and the request beside Run, then read the rows in a table and the receipt.
 *
 * <pre>{@code
 * var panel = new MonidToolPanel(MonidToolProvider.fromEnv().orElseThrow());
 * panel.search("google maps reviews");
 * }</pre>
 *
 * Every price check and the session budget are the provider's; the panel only shows them.
 */
public class MonidToolPanel extends VBox {
    private final MonidToolProvider monid;
    private final TextField query = new TextField();
    private final Button searchButton = new Button("Search");
    private final Label found = muted("");
    private final TableView<Map<String, Object>> endpoints = new TableView<>();
    private final Label endpointTitle = styled(new Label("No endpoint chosen"), "monid-endpoint");
    private final Label endpointSummary = muted("Search, then choose an endpoint to see its fields.");
    private final VBox formHolder = new VBox();
    private final Label price = styled(new Label(""), "monid-price");
    private final Label preview = styled(new Label(""), "monid-mono");
    private final Button runButton = new Button("Run");
    private final Label status = muted("");
    private final TableView<Map<String, Object>> results = new TableView<>();
    private final Label receipt = styled(new Label(""), "monid-receipt");
    private final Label wallet = muted("");
    private final TableColumn<Map<String, Object>, Object> timeColumn;
    private MonidSchemaForm form;
    private Map<String, Object> inspection;
    private CompletableFuture<?> pending;
    private java.util.function.BiFunction<String, String, Map<String, Object>> presets = (p, e) -> null;
    /** Counts endpoint choices, so a reply for an endpoint chosen before the current one is dropped. */
    private int selection;

    public MonidToolPanel(MonidToolProvider monid) {
        this.monid = Objects.requireNonNull(monid, "monid");
        getStyleClass().add("monid-panel");
        setSpacing(14);

        query.setPromptText("What data do you need? For example, google maps reviews");
        query.getStyleClass().add("monid-input");
        query.setOnAction(e -> search(query.getText()));
        searchButton.setOnAction(e -> search(query.getText()));
        HBox.setHgrow(query, Priority.ALWAYS);
        var searchRow = row(query, searchButton);

        endpoints.getStyleClass().add("monid-table");
        endpoints.setPlaceholder(muted("No endpoints yet"));
        endpoints.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        endpoints.setPrefHeight(230);
        var priceColumn = column("Price", r -> r.get("price"), 190);
        priceColumn.setComparator(Comparator.comparingDouble(MonidToolPanel::priceOf));
        priceColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        priceColumn.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || !(item instanceof Map<?, ?> m) ? null : String.valueOf(m.get("price")));
            }
        });
        timeColumn = column("Typical time", r -> r.get("p50Ms") instanceof Number n ? n.longValue() : null, 100);
        timeColumn.setComparator(Comparator.nullsLast(Comparator.comparingLong((Object v) -> ((Number) v).longValue())));
        timeColumn.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || !(item instanceof Number n) ? null : seconds(n.longValue()));
            }
        });
        endpoints.getColumns().setAll(List.of(
                column("Provider", r -> r.get("provider"), 100),
                column("Endpoint", r -> r.get("endpoint"), 200),
                priceColumn,
                timeColumn,
                column("Status", r -> r.get("status"), 64),
                column("Description", r -> r.get("description"), 260)));
        timeColumn.setVisible(false);
        endpoints.getSortOrder().setAll(List.of(priceColumn));
        endpoints.getSelectionModel().selectedItemProperty().addListener((o, old, row) -> {
            if (row != null) select(String.valueOf(row.get("provider")), String.valueOf(row.get("endpoint")));
        });

        endpointSummary.setWrapText(true);
        preview.setWrapText(true);
        runButton.getStyleClass().add("monid-run");
        runButton.setDisable(true);
        runButton.setOnAction(e -> runSelected());
        price.setMinWidth(Region.USE_PREF_SIZE);
        var runRow = row(runButton, price, gap(), status);

        results.getStyleClass().add("monid-table");
        results.setPlaceholder(muted("Run the endpoint to see its rows"));
        results.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        results.setPrefHeight(260);
        receipt.setWrapText(true);

        getChildren().addAll(
                row(section("Find an endpoint"), gap(), wallet), searchRow, found, endpoints,
                section("Endpoint"), endpointTitle, endpointSummary, formHolder, preview, runRow,
                section("Results"), results, receipt);
    }

    /**
     * Values to fill in when an endpoint is chosen, by field name, or {@code null} for none. A
     * replay uses it to start each form with the input its run was recorded with.
     */
    public void setInputPresets(java.util.function.BiFunction<String, String, Map<String, Object>> presets) {
        this.presets = presets == null ? (p, e) -> null : presets;
    }

    /** Runs {@code /v1/discover} for the query and lists the endpoints by price. */
    public CompletableFuture<Map<String, Object>> search(String text) {
        if (text == null || text.isBlank()) return CompletableFuture.completedFuture(Map.of());
        query.setText(text.strip());
        busy("Searching");
        return track(monid.discover(text.strip(), 12), () -> true, result -> {
            List<Map<String, Object>> rows = rows(result);
            endpoints.getItems().setAll(rows);
            endpoints.sort();
            // Discover gives a typical time only for some endpoints; hide the column when none has one.
            timeColumn.setVisible(rows.stream().anyMatch(r -> r.get("p50Ms") != null));
            int hidden = result.get("hidden") instanceof Number n ? n.intValue() : 0;
            found.setText(rows.size() + " endpoints" + (hidden > 0 ? ", " + hidden + " hidden: over "
                    + MonidPricing.money(monid.callLimitUsd()) + (monid.hasCallCap() ? " a call" : ", what the budget has left")
                    + ", or down" : "") + ". Sorted by price.");
            done("");
        });
    }

    /** Reads an endpoint with {@code /v1/inspect} and builds its form. */
    public CompletableFuture<Map<String, Object>> select(String provider, String endpoint) {
        int chosen = ++selection;
        // Until this endpoint's fields arrive there is nothing to run: the last endpoint's form goes.
        inspection = null;
        form = null;
        formHolder.getChildren().clear();
        price.setText("");
        preview.setText("");
        runButton.setDisable(true);
        endpointTitle.setText(provider + "  " + endpoint);
        busy("Reading " + endpoint);
        return track(monid.inspect(provider, endpoint), () -> chosen == selection, info -> {
            inspection = info;
            endpointTitle.setText(provider + "  " + endpoint);
            String summary = String.valueOf(info.getOrDefault("summary", ""));
            if (summary.isBlank()) summary = String.valueOf(info.getOrDefault("description", ""));
            String notes = String.valueOf(info.getOrDefault("priceNotes", ""));
            endpointSummary.setText(summary + (notes.isBlank() ? "" : "  " + notes));
            form = new MonidSchemaForm(MonidSchemaForm.fields(info));
            Map<String, Object> preset = presets.apply(provider, endpoint);
            if (preset != null) form.fill(preset);
            form.addChangeListener(this::refreshPrice);
            formHolder.getChildren().setAll(form);
            results.getItems().clear();
            results.getColumns().clear();
            refreshPrice();
            done("");
        });
    }

    /** Validates the form and runs the chosen endpoint. */
    public CompletableFuture<Map<String, Object>> runSelected() {
        if (form == null || inspection == null) return CompletableFuture.failedFuture(new IllegalStateException("No endpoint chosen"));
        List<String> errors = form.validate();
        if (!errors.isEmpty()) {
            fail(errors.get(0));
            return CompletableFuture.failedFuture(new IllegalArgumentException(errors.get(0)));
        }
        busy("Running");
        runButton.setDisable(true);
        String provider = String.valueOf(inspection.get("provider"));
        String endpoint = String.valueOf(inspection.get("endpoint"));
        int chosen = selection;
        return track(monid.run(provider, endpoint, form.input()), () -> chosen == selection, result -> {
            showRows(rows(result), result);
            showReceipt(MonidGeneric.map(result.get("receipt")));
            refreshPrice();
            done(result.get("count") + " rows");
            refreshWallet();
        });
    }

    /** Reads the wallet balance into the line above the search field. */
    public CompletableFuture<Map<String, Object>> refreshWallet() {
        return monid.wallet().whenComplete((w, e) -> fx(() -> wallet.setText(e != null ? "Wallet unavailable"
                : "Wallet " + w.get("text") + "   Session " + MonidPricing.money(monid.spentUsd())
                + " of " + MonidPricing.money(monid.sessionBudget()))));
    }

    public TextField queryField() { return query; }
    public TableView<Map<String, Object>> endpointTable() { return endpoints; }
    public MonidSchemaForm form() { return form; }
    public Label priceLabel() { return price; }
    public Label requestPreview() { return preview; }
    public Button runButton() { return runButton; }
    public Label statusLabel() { return status; }
    public TableView<Map<String, Object>> resultTable() { return results; }
    public Label receiptLabel() { return receipt; }
    public Label walletLabel() { return wallet; }

    private void refreshPrice() {
        if (form == null || inspection == null) return;
        var quote = MonidPricing.quote(inspection.get("rawPrice"), MonidGeneric.priced(form.input()), MonidGeneric.defaults(inspection));
        String verdict;
        String effect = MonidGeneric.text(inspection.get("sideEffect"));
        if (!effect.isEmpty() && !monid.allowsSideEffects()) verdict = "refused, it may change data (" + effect + ")";
        else if (quote.usd() == null) verdict = "open-ended, will be refused";
        else if (monid.hasCallCap() && quote.usd() > monid.maxCost()) verdict = "over the " + MonidPricing.money(monid.maxCost()) + " cap";
        else if (quote.usd() > monid.availableUsd() + 1e-12) verdict = "past the session budget";
        else verdict = null;
        price.setText(quote.label() + (verdict == null ? "" : ", " + verdict));
        price.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("refused"), verdict != null);
        runButton.setDisable(verdict != null || pending != null);
        var request = new java.util.LinkedHashMap<String, Object>();
        request.put("provider", inspection.get("provider"));
        request.put("endpoint", inspection.get("endpoint"));
        request.put("input", form.input());
        if (verdict == null) request.put("maxCost", monid.capFor(quote.usd(), null));
        preview.setText("POST /v1/run  " + MonidJson.encode(request));
    }

    private void showRows(List<Map<String, Object>> rows, Map<String, Object> result) {
        List<Map<String, Object>> sample = rows.subList(0, Math.min(rows.size(), 20));
        Set<String> keys = new LinkedHashSet<>();
        for (Map<String, Object> row : sample) keys.addAll(row.keySet());
        // Leave out columns that are empty in every row, and ids and links unless little else is left.
        keys.removeIf(k -> sample.stream().allMatch(r -> r.get(k) == null || String.valueOf(r.get(k)).isBlank()));
        List<String> chosen = new ArrayList<>(keys.stream().filter(k -> !boring(k)).limit(8).toList());
        if (chosen.size() < 3) chosen = keys.stream().limit(8).toList();
        results.getColumns().setAll(chosen.stream().map(k -> {
            double average = sample.stream().mapToInt(r -> String.valueOf(r.getOrDefault(k, "")).length()).average().orElse(0);
            return column(k, r -> r.get(k), average > 40 ? 360 : average > 14 ? 150 : 90);
        }).toList());
        if (rows.isEmpty() && result.get("item") instanceof Map<?, ?> item) {
            results.getColumns().setAll(List.of(column("Field", r -> r.get("field"), 160), column("Value", r -> r.get("value"), 400)));
            List<Map<String, Object>> pairs = new ArrayList<>();
            item.forEach((k, v) -> pairs.add(Map.of("field", String.valueOf(k), "value", String.valueOf(v))));
            results.getItems().setAll(pairs);
        } else {
            results.getItems().setAll(rows);
        }
    }

    private void showReceipt(Map<String, Object> r) {
        boolean cached = Boolean.TRUE.equals(r.get("cached"));
        String estimate = cached || String.valueOf(r.getOrDefault("estimate", "")).isEmpty() ? "" : "   estimated " + r.get("estimate");
        long ms = r.get("ms") instanceof Number n ? n.longValue() : 0;
        receipt.setText("Receipt   " + r.get("provider") + " " + r.get("endpoint") + "   billed " + r.get("cost") + estimate
                + "   " + (cached ? "cached" : seconds(ms) + "   run " + r.get("runId"))
                + "   session " + MonidPricing.money(monid.spentUsd()) + " of " + MonidPricing.money(monid.sessionBudget()));
    }

    /** Shows {@code work}'s outcome, unless {@code current} says another endpoint was chosen since; then it is cancelled. */
    private <T> CompletableFuture<T> track(CompletableFuture<T> work, java.util.function.BooleanSupplier current,
                                           java.util.function.Consumer<T> onFx) {
        pending = work;
        CompletableFuture<T> shown = new CompletableFuture<>();
        work.whenComplete((value, failure) -> fx(() -> {
            if (pending == work) pending = null;
            if (!current.getAsBoolean()) {
                shown.cancel(false);
            } else if (failure != null) {
                Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
                fail(cause.getMessage());
                refreshPrice();
                shown.completeExceptionally(cause);
            } else {
                onFx.accept(value);
                shown.complete(value);
            }
        }));
        return shown;
    }

    private void busy(String text) {
        status.setText(text + "…");
        status.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("error"), false);
    }

    private void done(String text) {
        status.setText(text);
        status.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("error"), false);
    }

    private void fail(String text) {
        status.setText(text);
        status.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("error"), true);
    }

    private static boolean boring(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        return k.equals("id") || k.endsWith("_id") || k.endsWith("url") || k.equals("cid") || k.startsWith("hours");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> result) {
        return result.get("rows") instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
    }

    private static double priceOf(Object row) {
        return row instanceof Map<?, ?> m && m.get("priceUsd") instanceof Number n ? n.doubleValue() : Double.MAX_VALUE;
    }

    private static TableColumn<Map<String, Object>, Object> column(String title, Function<Map<String, Object>, Object> value, double width) {
        var column = new TableColumn<Map<String, Object>, Object>(title);
        column.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(cell(value.apply(c.getValue()))));
        column.setPrefWidth(width);
        return column;
    }

    private static Object cell(Object value) {
        if (value instanceof Double d && d == Math.rint(d) && Math.abs(d) < 1e15) return d.longValue();
        return value;
    }

    private static String seconds(long ms) {
        return ms < 1000 ? ms + " ms" : String.format(Locale.ROOT, "%.1f s", ms / 1000.0);
    }

    private static void fx(Runnable task) {
        if (Platform.isFxApplicationThread()) task.run();
        else Platform.runLater(task);
    }

    private static HBox row(javafx.scene.Node... nodes) {
        var row = new HBox(10, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Region gap() {
        var gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        return gap;
    }

    private static Label section(String text) {
        return styled(new Label(text), "monid-section");
    }

    private static Label muted(String text) {
        return styled(new Label(text), "monid-muted");
    }

    private static <T extends javafx.scene.Node> T styled(T node, String style) {
        node.getStyleClass().add(style);
        return node;
    }
}
