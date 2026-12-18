package dev.openuifx.adapter;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Four places where lang-core 1.3.0's evaluator differs from the written spec, through the view's
 * public API: each program streams one character per frame, finishes, and must equal a batch render.
 * Two are corrected ({@link LanguageRules}); two are inherited and pinned here, as
 * docs/spec-compatibility.md explains.
 */
class EvaluatorDivergenceTest {
    private record Done(List<String> texts, List<OpenUIErrorCode> errors) {}

    private static Done stream(String source) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        for (int i = 0; i < source.length(); i++) {
            view.push(source.substring(i, i + 1));
            view.flush();
        }
        view.finish();
        view.flush();
        return new Done(texts(view), codes(view.getErrors()));
    }

    private static Done batch(String source) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 640, 480);
        view.setText(source);
        view.flush();
        return new Done(texts(view), codes(view.getErrors()));
    }

    /** The finished stream, checked against a batch render of the same text. */
    private static Done render(String source) {
        var streamed = stream(source);
        assertEquals(batch(source), streamed, source);
        return streamed;
    }

    private static List<OpenUIErrorCode> codes(List<OpenUIError> errors) {
        return errors.stream().map(OpenUIError::getCode).toList();
    }

    private static List<String> texts(Node node) {
        var out = new ArrayList<String>();
        collect(node, out);
        return out;
    }

    private static void collect(Node node, List<String> out) {
        if (node instanceof Labeled labeled && !labeled.getText().isEmpty()) out.add(labeled.getText());
        if (node instanceof Text text && !text.getText().isEmpty()) out.add(text.getText());
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, out);
    }

    // §3.1: member access on a component instance gives null. lang-core reads the element object's fields.
    @Test void memberAccessOnAComponentIsNull() throws Exception {
        fx(() -> {
            assertEquals(new Done(List.of("v="), List.of()),
                    render("root = TextContent(\"v=\" + TextContent(\"foo\").props.text)"));
            assertEquals(new Done(List.of("v="), List.of()),
                    render("root = TextContent(\"v=\" + TextContent(\"foo\").type)"));
            assertEquals(new Done(List.of("v="), List.of()),
                    render("t = TextContent(\"foo\")\nroot = TextContent(\"v=\" + t.props.text)"));
            // Data keeps its fields.
            assertEquals(new Done(List.of("v=foo"), List.of()),
                    render("t = {props: {text: \"foo\"}}\nroot = TextContent(\"v=\" + t.props.text)"));
        });
    }

    // §8.4: an invalid component is left out of an array in a computed expression, with its diagnostic.
    @Test void invalidComponentInAComputedArrayIsLeftOut() throws Exception {
        fx(() -> {
            assertEquals(new Done(List.of("v=1"), List.of(OpenUIErrorCode.TypeMismatch)),
                    render("root = TextContent(\"v=\" + @Count([TextContent(42),1]))"));
            assertEquals(new Done(List.of("v=1"), List.of(OpenUIErrorCode.MissingRequired)),
                    render("root = TextContent(\"v=\" + @Count([TextContent(),1]))"));
            assertEquals(new Done(List.of("v=2"), List.of()),
                    render("root = TextContent(\"v=\" + @Count([TextContent(\"ok\"),1]))"));
            // A children slot is a value position, where the parser itself leaves the call out.
            assertEquals(new Done(List.of("ok"), List.of(OpenUIErrorCode.TypeMismatch)),
                    render("root = Stack([TextContent(42), TextContent(\"ok\")])"));
        });
    }

    // Inherited, as TypeScript lang-core gives it: Math.round(1 * 10 ** 310) / 10 ** 310 is NaN in JavaScript.
    @Test void roundOverflowIsTheReferenceNaN() throws Exception {
        fx(() -> {
            assertEquals(new Done(List.of("NaN"), List.of()), render("root = TextContent(\"\" + @Round(1, 310))"));
            assertEquals(new Done(List.of("NaN"), List.of()), render("root = TextContent(\"\" + @Round(1, -400))"));
            assertEquals(new Done(List.of("3.14"), List.of()), render("root = TextContent(\"\" + @Round(3.14159, 2))"));
        });
    }

    // Inherited from Kotlin lang-core: a number joined into a string inside the evaluator keeps its digits.
    // A number the view prints itself takes JavaScript's shortest form.
    @Test void numberJoinedInTheEvaluatorKeepsLangCoreDigits() throws Exception {
        fx(() -> {
            assertEquals(new Done(List.of("5.9604644775390625e-8"), List.of()),
                    render("root = TextContent(\"\" + 1/16777216)"));
            assertEquals(new Done(List.of("5.960464477539063e-8"), List.of()),
                    render("root = Stack([1/16777216])"));
        });
    }
}
