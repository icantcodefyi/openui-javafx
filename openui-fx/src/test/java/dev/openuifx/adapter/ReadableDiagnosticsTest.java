package dev.openuifx.adapter;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import com.openui.lang.OpenUIErrorSource;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** A slot that refers to a definition is named by it, as lang-core words {@code expects CardBox}. */
class ReadableDiagnosticsTest {

    private static List<String> messages(String program) throws Exception {
        return fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setText(program);
            view.flush();
            return view.getErrors().stream().map(OpenUIError::getMessage).toList();
        });
    }

    @Test
    void anActionOfTheWrongShapeNamesActionExpression() throws Exception {
        assertEquals(List.of("field \"/action\" expects ActionExpression but got object"),
                messages("root = Button(\"Click\", {steps: [{type: \"x\"}]})"));
        assertEquals(List.of("field \"/action\" expects ActionExpression but got number"),
                messages("root = Button(\"Click\", 5)"));
        assertEquals(List.of(), messages("root = Button(\"Click\", {steps: []})"));
    }

    @Test
    void aUnionThatIsNotAReferenceListsEachTypeOnce() {
        var error = new OpenUIError(OpenUIErrorSource.Parser, OpenUIErrorCode.TypeMismatch,
                "field \"/nowhere\" expects object | object | array | object but got string", "s1", "Button",
                "/nowhere", null, null, null);
        var readable = Diagnostics.readable(StandardLibrary.load(), List.of(error)).get(0);
        assertEquals("field \"/nowhere\" expects object | array but got string", readable.getMessage());
        assertEquals("s1", readable.getStatementId());
        assertEquals("Button", readable.getComponent());
    }

    @Test
    void otherMessagesAreLeftAlone() {
        var error = new OpenUIError(OpenUIErrorSource.Parser, OpenUIErrorCode.TypeMismatch,
                "field \"/label\" expects string but got number", null, "Button", "/label", null, null, null);
        var errors = List.of(error);
        assertSame(errors, Diagnostics.readable(StandardLibrary.load(), errors));
    }
}
