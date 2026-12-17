package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.event.EventType;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.Map;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class TypingDuringStreamingTest {
    private Stage stage;
    private OpenUIView view;
    private TextField input;
    private ComboBox<?> cabin;
    private Button tab;
    private String source;
    private int offset, renders, events, selected;

    @Test void editFlightBookingWhileActionsArrive() throws Exception {
        source = Files.readString(StreamingTortureTest.demoFiles().get(1));
        String marker = "actions = Buttons([";
        assertTrue(source.contains(marker));
        offset = source.indexOf(marker) + marker.length();
        try {
            fx(this::showForm);
            fx(() -> {
                assertTrue(input.isFocused());
                assertEquals("Maya Lin", input.getText());
                input.end();
                // Extend a real keyboard selection across six renders, then replace it.
                for (int i = 0; i < 3; i++) {
                    key(KeyEvent.KEY_PRESSED, KeyCode.LEFT, "", true);
                    key(KeyEvent.KEY_RELEASED, KeyCode.LEFT, "", true);
                }
                assertEquals("Lin", input.getSelectedText());
                String expected = "Maya ";
                for (char c : "chen".toCharArray()) {
                    var code = KeyCode.valueOf(Character.toString(Character.toUpperCase(c)));
                    key(KeyEvent.KEY_PRESSED, code, "", false);
                    key(KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, String.valueOf(c), false);
                    key(KeyEvent.KEY_RELEASED, code, "", false);
                    expected += c;
                    assertEquals(expected, input.getText());
                }
                key(KeyEvent.KEY_PRESSED, KeyCode.LEFT, "", true);
                key(KeyEvent.KEY_RELEASED, KeyCode.LEFT, "", true);
                assertEquals("n", input.getSelectedText());
                while (offset < source.length()) render(false);
                render(true);
                assertEquals(source, view.getText());
                assertEquals("Maya chen", input.getText());
            });
        } finally {
            fx(() -> { if (stage != null) stage.close(); });
        }
        assertTrue(selected > 0);
        var counts = Map.of("rendersWhileTyping", renders, "keyEvents", events, "withSelection", selected);
        StreamingCases.report("typing-during-streaming", counts);
        System.out.println("Typing during streaming " + counts);
    }

    private void showForm() {
        view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.push(source.substring(0, offset));
        view.flush();
        stage = new Stage();
        stage.setScene(new Scene(view, 800, 850));
        stage.show();
        stage.requestFocus();
        input = (TextField) view.lookup(".openui-input");
        cabin = (ComboBox<?>) view.lookup(".openui-select");
        assertEquals(1, cabin.getSelectionModel().getSelectedIndex());
        cabin.getSelectionModel().select(2);
        tab = (Button) view.lookupAll(".openui-tab-trigger").stream()
                .filter(n -> "compare".equals(n.getProperties().get("openui.tab.val"))).findFirst().orElseThrow();
        assertFalse(tab.getStyleClass().contains("openui-tab-trigger-active"));
        tab.fire();
        input.requestFocus();
    }

    private void key(EventType<KeyEvent> type, KeyCode code, String character, boolean shift) {
        var focus = stage.getScene().getFocusOwner();
        assertSame(input, focus);
        focus.fireEvent(new KeyEvent(type, character, code.getName(), code, shift, false, false, false));
        events++;
        render(false);
    }

    private void render(boolean finish) {
        String text = input.getText();
        int caret = input.getCaretPosition();
        var selection = input.getSelection();
        if (finish) view.finish();
        else {
            view.push(source.substring(offset, offset + 1));
            offset++;
            renders++;
            if (selection.getLength() > 0) selected++;
        }
        view.flush();
        view.applyCss();
        view.layout();
        assertEquals(!finish, view.isStreaming());
        assertSame(input, view.lookup(".openui-input"));
        assertSame(input, stage.getScene().getFocusOwner());
        assertTrue(input.isFocused());
        assertEquals(caret, input.getCaretPosition());
        assertEquals(selection, input.getSelection());
        assertEquals(text, input.getText());
        assertEquals(text, view.getState().get("$name"));
        assertSame(cabin, view.lookup(".openui-select"));
        assertEquals(2, cabin.getSelectionModel().getSelectedIndex());
        assertEquals("Business", view.getState().get("$cabin"));
        assertSame(tab, view.lookup(".openui-tab-trigger-active"));
        assertNotNull(view.lookup(".openui-table-grid"));
    }
}
