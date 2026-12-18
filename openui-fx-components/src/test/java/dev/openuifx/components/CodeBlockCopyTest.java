package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The copy button of a code listing: its confirmation, and what is left of it after the code changes. */
class CodeBlockCopyTest {

    @BeforeAll
    static void init() {
        FxTestSupport.ensureToolkit();
    }

    @Test
    void copyConfirmsWithoutRenamingTheButton() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = view("root = CodeBlock(\"java\", \"int x = 1;\")", true);
            Button copy = (Button) view.lookup(".openui-codeblock-copy");
            copy.fire();
            view.applyCss();
            assertEquals("Copy", copy.getText());
            assertEquals(ContentDisplay.GRAPHIC_ONLY, copy.getContentDisplay());
            assertEquals("Copied!", ((Label) copy.getGraphic()).getText());
            assertEquals("Copied to clipboard", copy.getAccessibleText());
            assertEquals(copy.getFont(), ((Label) copy.getGraphic()).getFont(), "the confirmation looks like the label");
        });
    }

    /** Fuzz seed 252584871: copied mid-stream, the finished block kept "Copied!" where a fresh render shows "Copy". */
    @Test
    void finishingTheStreamClearsAConfirmationOfTheUnfinishedCode() {
        FxTestSupport.runOnFxAndWait(() -> {
            for (List<String> stream : List.of(
                    List.of("root = CodeBlock(\"s0\", \"import", "root = CodeBlock(\"s0\", \"import\")"),
                    List.of("root = CodeBlock(\"s0\", \"imp", "root = CodeBlock(\"s0\", \"import os\")"),
                    List.of("root = MarkDownRenderer(\"```py\\nimp", "root = MarkDownRenderer(\"```py\\nimport os\\n```\")"))) {
                OpenUIView view = view(stream.get(0), false);
                ((Button) view.lookup(".openui-codeblock-copy")).fire();
                view.setText(stream.get(1));
                view.finish();
                view.flush();
                view.applyCss();
                Button copy = (Button) view.lookup(".openui-codeblock-copy");
                assertEquals("Copy", copy.getText(), stream.get(1));
                assertNull(copy.getGraphic(), stream.get(1));
                assertEquals(ContentDisplay.LEFT, copy.getContentDisplay(), stream.get(1));
                assertTrue(copy.getAccessibleText().startsWith("Copy "), copy.getAccessibleText());
            }
        });
    }

    private static OpenUIView view(String program, boolean finish) {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        Scene scene = new Scene(view, 480, 300);
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        view.setText(program);
        if (finish) view.finish();
        view.flush();
        view.applyCss();
        view.layout();
        return view;
    }
}
