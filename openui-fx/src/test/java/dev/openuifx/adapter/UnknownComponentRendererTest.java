package dev.openuifx.adapter;

import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** Spec §10: the host decides what an unknown component shows. */
class UnknownComponentRendererTest {
    private static final String PROGRAM = """
            root = Stack([a, Sparkline([1, 2]), b])
            a = TextContent("before")
            b = TextContent("after")
            """;

    // §8.4: the parser drops the call and the error is reported; by default nothing shows for it.
    @Test
    void unknownComponentIsDroppedByDefault() throws Exception {
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setText("root = Stack([TextContent(\"a\"), Fancy(\"x\")])");
            view.flush();
            assertEquals(List.of("a"), PatchStateTest.texts(view));
            assertTrue(notices(view).isEmpty());
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getCode() == OpenUIErrorCode.UnknownComponent
                    && "Fancy".equals(e.getComponent())));

            view.setText(PROGRAM);
            view.flush();
            assertEquals(List.of("before", "after"), PatchStateTest.texts(view));
        });
    }

    @Test
    void readyMadeNoticeNamesTheComponent() throws Exception {
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
            view.setText(PROGRAM);
            view.flush();
            assertEquals(List.of("before", "Unsupported component · Sparkline", "after"), PatchStateTest.texts(view));
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getCode() == OpenUIErrorCode.UnknownComponent));
        });
    }

    @Test
    void hostCanReplaceOrSuppressTheNotice() throws Exception {
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var asked = new ArrayList<String>();
            view.setUnknownComponentRenderer(name -> {
                asked.add(name);
                var label = new Label("Coming soon: " + name);
                label.getStyleClass().add("host-notice");
                return label;
            });
            view.setText(PROGRAM);
            view.flush();
            view.flush();
            assertEquals(List.of("Sparkline"), asked, "called once per name");
            assertEquals(List.of("Coming soon: Sparkline"), texts(view, "host-notice"));
            assertTrue(notices(view).isEmpty());

            view.setUnknownComponentRenderer(name -> null);
            view.flush();
            assertTrue(texts(view, "host-notice").isEmpty(), "a renderer swap rebuilds the notice");
            assertTrue(notices(view).isEmpty(), "null suppresses it");
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getCode() == OpenUIErrorCode.UnknownComponent),
                    "the diagnostic is still reported");

            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
            view.flush();
            assertEquals(List.of("Unsupported component · Sparkline"), notices(view), "the ready-made notice");

            view.setUnknownComponentRenderer(null);
            view.flush();
            assertEquals(List.of("before", "after"), PatchStateTest.texts(view), "null drops it again");
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getCode() == OpenUIErrorCode.UnknownComponent));

            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);

            view.setText("root = TextContent(\"only\")");
            view.flush();
            assertTrue(notices(view).isEmpty(), "the notice leaves with the name");
        });
    }

    // The notice takes the place of the call even when the slot reaches it through aliases.
    @Test
    void noticeStaysInPlaceThroughSeveralReferences() throws Exception {
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
            view.setText("root = Stack([a, TextContent(\"after\")])\na = b\nb = Fancy(\"x\")");
            view.flush();
            assertEquals(List.of("Unsupported component · Fancy", "after"), PatchStateTest.texts(view));
            view.setText("root = Stack([a, TextContent(\"after\")])\na = b\nb = c\nc = a");
            view.flush();
            assertEquals(List.of("after"), PatchStateTest.texts(view), "a reference cycle places nothing");
        });
    }

    private static List<String> notices(Parent root) { return texts(root, "openui-placeholder"); }

    private static List<String> texts(Parent root, String styleClass) {
        var out = new ArrayList<String>();
        collect(root, styleClass, out);
        return out;
    }

    private static void collect(Node node, String styleClass, List<String> out) {
        if (node instanceof Label l && (styleClass == null || l.getStyleClass().contains(styleClass))) out.add(l.getText());
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) collect(child, styleClass, out);
    }
}
