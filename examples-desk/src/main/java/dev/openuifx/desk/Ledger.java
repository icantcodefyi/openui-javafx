package dev.openuifx.desk;

import dev.openuifx.OpenUIValues;
import dev.openuifx.api.ToolProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import javafx.beans.Observable;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * The host app's data: this month's expense claims. The table shows the list, and
 * {@link #tools()} lets {@code Query} and {@code Mutation} statements read and change it.
 * Use it on the JavaFX application thread only.
 */
public final class Ledger {
    /** Tool descriptions for the system prompt. They match the handlers in {@link #tools()}. */
    public static final List<String> TOOLS = List.of(
            "pending_expenses() returns {rows: [{id, person, merchant, category, amount, price}], count, total}, the claims waiting for review",
            "spend_by_category() returns {rows: [{category, amount, price}], total}, this month's spend",
            "approve_up_to({limit}) approves every pending claim at or under limit dollars and returns {approved}",
            "ask_submitter({id, question}) sends the question to the person who filed the claim and marks it Asked");

    // Status and note changes count as list changes, so the table and totals refresh.
    private final ObservableList<Expense> expenses = FXCollections.observableArrayList(
            expense -> new Observable[] {expense.statusProperty(), expense.noteProperty()});

    public static Ledger sample() {
        var ledger = new Ledger();
        ledger.expenses.addAll(
                new Expense("E-1031", "2 Mar", "Priya Nair", "Northline Rail", "Travel", 184.20),
                new Expense("E-1032", "3 Mar", "Tom Becker", "Harbor Cafe", "Meals", 46.50),
                new Expense("E-1033", "4 Mar", "Ana Ruiz", "Cloudnote", "Software", 96.00),
                new Expense("E-1034", "5 Mar", "Priya Nair", "Hotel Arden", "Lodging", 412.00),
                new Expense("E-1035", "6 Mar", "Sam Okafor", "City Cabs", "Travel", 38.75),
                new Expense("E-1036", "9 Mar", "Tom Becker", "Paper & Co", "Office", 27.40),
                new Expense("E-1037", "10 Mar", "Ana Ruiz", "Fieldwork Conf", "Training", 650.00),
                new Expense("E-1038", "11 Mar", "Sam Okafor", "Harbor Cafe", "Meals", 88.10));
        for (String settled : List.of("E-1031", "E-1033", "E-1036")) ledger.find(settled).orElseThrow().statusProperty().set("Approved");
        return ledger;
    }

    public ObservableList<Expense> expenses() { return expenses; }

    public Optional<Expense> find(String id) {
        return expenses.stream().filter(expense -> expense.id().equals(id)).findFirst();
    }

    public List<Expense> pending() { return expenses.stream().filter(Expense::isPending).toList(); }

    /** Approves every pending claim at or under the limit and returns how many it approved. */
    public int approveUpTo(double limit) {
        int approved = 0;
        for (Expense expense : pending()) {
            if (expense.amount() <= limit) {
                expense.statusProperty().set("Approved");
                approved++;
            }
        }
        return approved;
    }

    /** Records a question for the submitter. A real app would send an email or a chat message. */
    public void ask(String id, String question) {
        Expense expense = find(id).orElseThrow(() -> new IllegalArgumentException("No claim " + id));
        expense.statusProperty().set("Asked");
        expense.noteProperty().set(question);
    }

    /** One line for the status bar and for a live model's context. */
    public String summary() {
        var pending = pending();
        return pending.size() + " pending, " + money(pending.stream().mapToDouble(Expense::amount).sum()) + " waiting";
    }

    /** Serves the tools in {@link #TOOLS}. Numbers arrive as {@code Double}, text as {@code String}. */
    public ToolProvider tools() {
        var tools = new LinkedHashMap<String, Function<Map<String, Object>, CompletableFuture<?>>>();
        tools.put("pending_expenses", args -> done(pendingData()));
        tools.put("spend_by_category", args -> done(spendData()));
        tools.put("approve_up_to", args -> {
            double limit = Double.parseDouble(OpenUIValues.text(args.get("limit")));
            return done(Map.of("approved", approveUpTo(limit)));
        });
        tools.put("ask_submitter", args -> {
            ask(OpenUIValues.text(args.get("id")), OpenUIValues.text(args.get("question")));
            return done(Map.of("id", args.get("id")));
        });
        return ToolProvider.of(tools);
    }

    private Map<String, Object> pendingData() {
        var rows = new ArrayList<Map<String, Object>>();
        for (Expense expense : pending()) {
            rows.add(Map.of("id", expense.id(), "person", expense.person(), "merchant", expense.merchant(),
                    "category", expense.category(), "amount", expense.amount(), "price", money(expense.amount())));
        }
        double total = pending().stream().mapToDouble(Expense::amount).sum();
        return Map.of("rows", rows, "count", rows.size(), "total", money(total));
    }

    private Map<String, Object> spendData() {
        var byCategory = new TreeMap<String, Double>();
        for (Expense expense : expenses) byCategory.merge(expense.category(), expense.amount(), Double::sum);
        var rows = new ArrayList<Map<String, Object>>();
        byCategory.forEach((category, amount) -> rows.add(Map.of("category", category, "amount", amount, "price", money(amount))));
        double total = byCategory.values().stream().mapToDouble(Double::doubleValue).sum();
        return Map.of("rows", rows, "total", money(total));
    }

    static String money(double amount) { return String.format(Locale.US, "$%,.2f", amount); }

    private static CompletableFuture<Object> done(Object value) { return CompletableFuture.completedFuture(value); }
}
