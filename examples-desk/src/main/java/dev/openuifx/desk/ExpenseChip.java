package dev.openuifx.desk;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;

/**
 * Renders {@code ExpenseChip(id)}: a link to one claim in the host's ledger.
 *
 * <p>The model only writes the id. The text comes from the ledger and is bound to the claim's
 * status, so the chip changes as soon as the host app approves or queries the claim, with no
 * new message from the model. A click shows the claim in the host's table.
 */
final class ExpenseChip implements FxComponent {
    private final Ledger ledger;
    private final Consumer<Expense> reveal;

    ExpenseChip(Ledger ledger, Consumer<Expense> reveal) {
        this.ledger = ledger;
        this.reveal = reveal;
    }

    @Override
    public Node create(UINode node, RenderContext ctx) {
        var chip = new Chip();
        update(chip, node, ctx);
        return chip;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Chip chip)) return false;
        String id = node.props().string("id");
        chip.setStyle("-fx-text-fill: " + ctx.theme().foreground() + "; -fx-underline: true; -fx-padding: 0;");
        chip.show(id, ledger.find(id).orElse(null));
        return true;
    }

    private final class Chip extends Hyperlink {
        private Expense shown;

        Chip() {
            getStyleClass().add("desk-expense-chip");
            setOnAction(event -> {
                if (shown != null) reveal.accept(shown);
            });
        }

        void show(String id, Expense expense) {
            if (expense == shown && expense != null) return;
            shown = expense;
            textProperty().unbind();
            // While the id streams in, "E-10" names no claim yet, so show it as typed.
            if (expense == null) {
                setText(id == null ? "" : id);
                setDisable(true);
                return;
            }
            textProperty().bind(Bindings.concat(expense.merchant(), " · ", expense.statusProperty()));
            setDisable(false);
        }
    }
}
