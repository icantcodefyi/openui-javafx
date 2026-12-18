package dev.openuifx.components.forms;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.beans.Observable;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How much of a 20-field form changes when one field is edited or one chunk arrives. Counts the
 * component updates the reconciler runs, and every change to a visible property of every node in
 * the view: text, prompt, editable, disabled, visible, managed, style, style classes, accessible
 * text and help, graphic and skin. A control's skin nodes are not counted: the skin redraws what
 * changed in the control. Run with {@code --tests '*PreciseUpdateTest'} to print the numbers.
 */
class PreciseUpdateTest {
    private static final int FIELDS = 20;

    /** Component updates by type, and node property changes by property name. */
    private static final class Counts {
        final Map<String, Integer> updates = new TreeMap<>();
        final Map<String, Integer> changes = new TreeMap<>();
        int creates;

        void reset() {
            updates.clear();
            changes.clear();
            creates = 0;
        }

        int updates() { return updates.values().stream().mapToInt(Integer::intValue).sum(); }

        int changes() { return changes.values().stream().mapToInt(Integer::intValue).sum(); }

        @Override public String toString() {
            return "creates=" + creates + ", updates=" + updates() + " " + updates
                    + ", property changes=" + changes() + " " + changes;
        }
    }

    private final Counts counts = new Counts();
    private final Set<Node> watched = Collections.newSetFromMap(new IdentityHashMap<>());

    private ComponentRegistry counting(ComponentRegistry base) {
        var wrapped = new ComponentRegistry();
        base.all().forEach((type, delegate) -> wrapped.register(type, new FxComponent() {
            @Override public Node create(UINode node, RenderContext ctx) {
                counts.creates++;
                return delegate.create(node, ctx);
            }

            @Override public Node recreate(Node previous, UINode node, RenderContext ctx) {
                counts.creates++;
                return delegate.recreate(previous, node, ctx);
            }

            @Override public void skipped(Node existing, UINode node) { delegate.skipped(existing, node); }

            @Override public boolean update(Node existing, UINode node, RenderContext ctx) {
                counts.updates.merge(type, 1, Integer::sum);
                return delegate.update(existing, node, ctx);
            }
        }));
        return wrapped;
    }

    /** Listens to every node in the view once, including nodes added since the last call. */
    private void watch(Node node) {
        if (watched.add(node)) {
            count(node.disableProperty(), "disable");
            count(node.visibleProperty(), "visible");
            count(node.managedProperty(), "managed");
            count(node.styleProperty(), "style");
            count(node.accessibleTextProperty(), "accessibleText");
            count(node.accessibleHelpProperty(), "accessibleHelp");
            node.getStyleClass().addListener((ListChangeListener<String>) c -> bump("styleClass"));
            if (node instanceof Labeled labeled) {
                count(labeled.textProperty(), "text");
                count(labeled.graphicProperty(), "graphic");
            }
            if (node instanceof TextInputControl input) {
                count(input.textProperty(), "text");
                count(input.promptTextProperty(), "promptText");
                count(input.editableProperty(), "editable");
            }
            if (node instanceof javafx.scene.text.Text text) count(text.textProperty(), "text");
            if (node instanceof javafx.scene.control.Control control) count(control.skinProperty(), "skin");
        }
        // A control's skin redraws itself; count the control's own properties, not its skin's nodes.
        if (node instanceof Parent parent && !(node instanceof javafx.scene.control.Control))
            for (Node child : parent.getChildrenUnmodifiable()) watch(child);
    }

    private void count(Observable property, String name) {
        property.addListener(o -> bump(name));
    }

    private void bump(String name) { counts.changes.merge(name, 1, Integer::sum); }

    private static String field(int i) {
        return "FormControl(\"Field " + i + "\", Input(\"f" + i + "\", \"Value " + i + "\", \"text\"))";
    }

    private static String form(int fields) {
        var items = new ArrayList<String>();
        for (int i = 1; i <= fields; i++) items.add(field(i));
        return "root = Stack([form, note])\nform = Form(\"order\", Buttons([Button(\"Send\")]), ["
                + String.join(", ", items) + "])\n";
    }

    private OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), counting(StandardComponents.createRegistry()));
        new Scene(view, 800, 1600);
        return view;
    }

    private void settle(OpenUIView view) {
        view.flush();
        view.applyCss();
        view.layout();
        watch(view);
    }

    private List<TextInputControl> inputs(OpenUIView view) {
        return view.lookupAll(".openui-input").stream().map(TextInputControl.class::cast).toList();
    }

    @Test
    void editingOneFieldTouchesOnlyThatField() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            view.setText(form(FIELDS) + "note = TextContent(\"Thanks\")");
            settle(view);
            var inputs = inputs(view);
            assertEquals(FIELDS, inputs.size());
            // The first frame after a node is created visits it once more; measure a later edit.
            inputs.get(6).insertText(0, "x");
            settle(view);
            counts.reset();

            inputs.get(6).insertText(1, "y");
            settle(view);
            System.out.println("Edit one of " + FIELDS + " fields: " + counts);
            assertEquals(0, counts.creates);
            // The keystroke itself, and nothing else in the form.
            assertEquals(Map.of("text", 1), counts.changes, counts.toString());
            // Only the path from the root to the edited field runs.
            assertEquals(Map.of("Stack", 1, "Form", 1, "FormControl", 1, "Input", 1), counts.updates, counts.toString());
        });
    }

    @Test
    void oneChunkAfterTheFormLeavesItsFieldsAlone() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            view.push(form(FIELDS) + "note = TextContent(\"Than");
            settle(view);
            counts.reset();

            view.push("ks, we");
            settle(view);
            System.out.println("Chunk after a " + FIELDS + "-field form: " + counts);
            assertEquals(0, counts.creates);
            // The note's accessible text; its words are new Text nodes.
            assertEquals(Map.of("accessibleText", 1), counts.changes, counts.toString());
            // The form runs once and skips every field.
            assertEquals(Map.of("Stack", 1, "Form", 1, "TextContent", 1), counts.updates, counts.toString());
        });
    }

    @Test
    void oneChunkInsideTheFormUpdatesOnlyTheFieldItReaches() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            String source = form(FIELDS);
            String cut = source.substring(0, source.indexOf("\"Value 20\"") + "\"Value".length());
            view.push(cut);
            settle(view);
            counts.reset();

            view.push(" 2");
            settle(view);
            System.out.println("Chunk inside the 20th of " + FIELDS + " fields: " + counts);
            assertEquals(0, counts.creates);
            assertEquals(Map.of("promptText", 1), counts.changes, counts.toString());
            assertEquals(Map.of("Stack", 1, "Form", 1, "FormControl", 1, "Input", 1), counts.updates, counts.toString());
        });
    }
}
