package dev.openuifx.desk;

import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIValues;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The standard library plus {@code ExpenseChip}, wired to a ledger. */
public final class DeskLibrary {
    private DeskLibrary() {}

    private static final String EXPENSE_CHIP = """
            {"type": "object",
             "description": "A live link to one expense claim, by id. Shows the merchant and the current status, and selects the claim in the app's table when clicked.",
             "properties": {"id": {"type": "string"}},
             "required": ["id"]}
            """;

    /** The spec the model and the parser share. */
    public static LibrarySpec spec() {
        return LibrarySpec.fromJson(StandardLibrary.spec()).extend()
                .add("ExpenseChip", OpenUIValues.object(EXPENSE_CHIP), "Card.children")
                .build();
    }

    /** The system prompt for a live model: the library, Query and Mutation, and the ledger's tools. */
    public static String prompt() {
        return spec().prompt(Map.of("tools", Ledger.TOOLS, "additionalRules", List.of(
                "Pass {revision: $revision} in the arguments of every Query. The app changes $revision when its data changes.",
                "Show a claim with ExpenseChip(id) rather than repeating its merchant and status.")));
    }

    /**
     * A view that renders the desk library, reads and writes the ledger through its tools,
     * and calls {@code reveal} when someone clicks an expense chip.
     */
    public static OpenUIView createView(Ledger ledger, Consumer<Expense> reveal) {
        var registry = StandardComponents.createRegistry()
                .register("ExpenseChip", new ExpenseChip(ledger, reveal));
        var view = new OpenUIView(spec().library(), registry);
        view.setToolProvider(ledger.tools());
        return view;
    }
}
