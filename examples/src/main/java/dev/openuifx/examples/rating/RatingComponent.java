package dev.openuifx.examples.rating;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.Theme;
import dev.openuifx.api.UINode;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

/**
 * Renders {@code Rating(name, label?, max?, value?, action?)} as a row of star buttons.
 *
 * <p>The value comes from a {@code $variable} when one is bound, otherwise from the
 * enclosing form, otherwise from a literal. A click writes it back the same way and
 * then runs the action.
 */
public final class RatingComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        var stars = new Stars();
        update(stars, node, ctx);
        return stars;
    }

    @Override
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof Stars stars)) return false;
        stars.show(node.props(), ctx);
        return true;
    }

    /** The mounted node. It keeps the latest props so its click handlers never go stale. */
    private static final class Stars extends HBox {
        private final Label caption = new Label();
        private Props props;
        private RenderContext ctx;

        Stars() {
            super(2);
            setAlignment(Pos.CENTER_LEFT);
            getStyleClass().add("openui-rating");
            caption.getStyleClass().add("openui-rating-label");
            getChildren().add(caption);
        }

        void show(Props props, RenderContext ctx) {
            this.props = props;
            this.ctx = ctx;
            String label = props.string("label");
            caption.setText(label == null ? "" : label);
            caption.setVisible(label != null);
            caption.setManaged(label != null);

            // While the max argument streams in, add or remove stars only at the end.
            // Existing buttons stay mounted, so a focused star keeps focus.
            int max = Math.max(1, Math.min(10, toInt(props.number("max"), 5)));
            while (getChildren().size() - 1 < max) getChildren().add(star(getChildren().size()));
            getChildren().remove(max + 1, getChildren().size());

            // Until the model finishes the $variable name, a click would write to the
            // wrong variable, so the stars wait. They enable as soon as the name is complete.
            // Check isStreaming first: isProvisional opts the node out of skipping.
            Binding binding = props.binding("value");
            boolean nameIncomplete = binding != null && ctx.isStreaming()
                    && ctx.isProvisional(binding.stateName());

            Theme theme = ctx.theme();
            int value = currentValue();
            for (int i = 1; i <= max; i++) {
                var star = (Button) getChildren().get(i);
                boolean filled = i <= value;
                star.setText(filled ? "★" : "☆");
                star.setStyle("-fx-text-fill: " + (filled ? theme.accent() : theme.muted()) + ";");
                star.setAccessibleText(i + " of " + max + " stars");
                star.setDisable(nameIncomplete);
            }
        }

        private Button star(int stars) {
            var star = new Button();
            star.getStyleClass().add("openui-rating-star");
            star.setOnAction(event -> choose(stars));
            return star;
        }

        private int currentValue() {
            Binding binding = props.binding("value");
            if (binding != null) return toInt(ctx.read(binding), 0);
            String name = props.string("name");
            Object field = name == null ? null : ctx.form().value(name);
            return field != null ? toInt(field, 0) : toInt(props.number("value"), 0);
        }

        private void choose(int stars) {
            Double value = (double) stars;
            Binding binding = props.binding("value");
            if (binding != null) ctx.write(binding, value);
            String name = props.string("name");
            if (name != null) ctx.form().setValue(name, value);
            // Like built-in buttons, actions run only once the reply has finished.
            ActionRef action = props.action("action");
            if (action != null && !ctx.isStreaming()) ctx.dispatch(action);
        }

        private static int toInt(Object value, int fallback) {
            return value instanceof Number number ? (int) Math.round(number.doubleValue()) : fallback;
        }
    }
}
