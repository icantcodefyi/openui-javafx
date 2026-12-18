package dev.openuifx.adapter;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import com.openui.lang.OpenUIErrorSource;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Scene;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * §8.2 {@code parse-failed} and {@code parse-exception}, as lang-core 1.3.0's renderer runtime and
 * react-lang 1.3.0's {@code useOpenUIErrors} report them: once the response is finished, a
 * non-empty response with no statement fails to parse, and a parser that throws leaves no result.
 * While streaming both renderers publish no errors.
 */
class ParseFailureTest {
    private static OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view);
        return view;
    }

    private static List<OpenUIErrorCode> codes(List<OpenUIError> errors) {
        return errors.stream().map(OpenUIError::getCode).toList();
    }

    @Test void finishedProseReportsParseFailed() throws Exception {
        fx(() -> {
            for (String text : List.of("Sorry, I cannot help with that request.", "  \n", "// only a comment")) {
                var view = view();
                view.setText(text);
                view.flush();
                assertEquals(List.of(OpenUIErrorCode.ParseFailed), codes(view.getErrors()), text);
                var error = view.getErrors().get(0);
                assertEquals(OpenUIErrorSource.Parser, error.getSource());
                assertEquals("Response could not be parsed as valid openui-lang", error.getMessage());
                assertEquals("The entire response must be valid openui-lang code starting with root = Stack(...)",
                        error.getHint());
            }
        });
    }

    @Test void emptyResponseAndProgramsDoNotReportParseFailed() throws Exception {
        fx(() -> {
            for (String text : List.of("", "root = Stack([])", "Here you go:\n```openui\nroot = Stack([])\n```")) {
                var view = view();
                view.setText(text);
                view.flush();
                assertFalse(codes(view.getErrors()).contains(OpenUIErrorCode.ParseFailed), text);
            }
        });
    }

    @Test void streamedProseReportsParseFailedOnlyAtTheEnd() throws Exception {
        fx(() -> {
            var view = view();
            view.push("Sorry, I cannot ");
            view.flush();
            view.push("help with that request.");
            view.flush();
            assertEquals(List.of(), view.getErrors());
            assertEquals(List.of(), view.getStreamingErrors());
            view.finish();
            view.flush();
            assertEquals(List.of(OpenUIErrorCode.ParseFailed), codes(view.getErrors()));
        });
    }

    /**
     * §7: {@code root = null} deletes the entry, and pruning removes the rest, so the merged program
     * is empty. As when a react-lang host renders the text mergeStatements returns, an empty program
     * renders nothing and reports nothing.
     */
    @Test void patchThatDeletesEveryStatementDoesNotReportParseFailed() throws Exception {
        fx(() -> {
            var view = view();
            view.setText("root = Card([TextContent(\"hi\")])\n");
            view.flush();
            assertTrue(view.hasContent());
            view.applyPatch("root = null\n");
            view.flush();
            assertEquals("", view.getText());
            assertEquals(List.of(), view.getErrors());
            assertFalse(view.hasContent());

            // The same patch queued during a stream is merged at its end.
            var streamed = view();
            streamed.push("root = Card([TextContent(\"hi\")])\n");
            streamed.applyPatch("root = null\n");
            streamed.finish();
            streamed.flush();
            assertEquals("", streamed.getText());
            assertEquals(List.of(), streamed.getErrors());
            assertFalse(streamed.hasContent());

            // A later patch that adds a program back renders it.
            view.applyPatch("root = Card([TextContent(\"back\")])\n");
            view.flush();
            assertEquals(List.of(), view.getErrors());
            assertTrue(view.hasContent());
        });
    }

    @Test void parserExceptionIsReportedInsteadOfEscaping() throws Exception {
        fx(() -> {
            var session = new Session(StandardLibrary.load(), StandardComponents.createRegistry(), () -> {}, e -> {});
            session.program().beforeParse = () -> { throw new IllegalStateException("boom"); };
            session.set("root = TextContent(\"hi\")");
            assertNull(session.render());
            assertEquals(List.of(OpenUIErrorCode.ParseException), codes(session.errors()));
            var error = session.errors().get(0);
            assertEquals(OpenUIErrorSource.Parser, error.getSource());
            assertEquals("Parser crashed: boom", error.getMessage());
            assertEquals("The response may contain syntax the parser cannot handle", error.getHint());
        });
    }

    @Test void parserExceptionWhileStreamingWaitsForTheEnd() throws Exception {
        fx(() -> {
            var session = new Session(StandardLibrary.load(), StandardComponents.createRegistry(), () -> {}, e -> {});
            var program = session.program();
            program.beforeParse = () -> { throw new IllegalStateException("boom"); };
            session.push("root = TextContent(\"hi");
            assertNull(session.render());
            assertEquals(List.of(), session.errors());
            assertEquals(List.of(OpenUIErrorCode.ParseException), codes(session.streamingErrors()));
            // The end signal parses the whole text again, and a parser that now succeeds renders it.
            program.beforeParse = () -> {};
            session.push("\")");
            session.finish();
            assertNotNull(session.render());
            assertEquals(List.of(), session.errors());
        });
    }
}
