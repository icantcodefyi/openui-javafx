package dev.openuifx.adapter;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** §6.4 and §8.3: a missing tool reports tool-not-found with a hint that lists the provider's tools. */
class ToolNotFoundTest {
    private static ToolProvider tools() {
        var map = new LinkedHashMap<String, Function<Map<String, Object>, CompletableFuture<?>>>();
        map.put("tickets", args -> CompletableFuture.completedFuture(Map.of("rows", List.of())));
        map.put("users", args -> CompletableFuture.completedFuture(Map.of("rows", List.of())));
        return ToolProvider.of(map);
    }

    private static OpenUIView view(ToolProvider provider, String source) throws Exception {
        var view = fx(() -> {
            var v = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(v);
            v.setToolProvider(provider);
            v.setText(source);
            v.flush();
            return v;
        });
        settle(view);
        return view;
    }

    private static void settle(OpenUIView view) throws Exception {
        fx(view::flush);
        fx(view::flush);
    }

    private static OpenUIError notFound(OpenUIView view) throws Exception {
        return fx(() -> view.getErrors().stream().filter(e -> e.getCode() == OpenUIErrorCode.ToolNotFound)
                .findFirst().orElseThrow(() -> new AssertionError(view.getErrors().toString())));
    }

    @Test void queryHintListsTheTools() throws Exception {
        var view = view(tools(), "q = Query(\"nope\", {}, {rows: []})\nroot = TextContent(\"x\")");
        var error = notFound(view);
        assertEquals("Query tool \"nope\" not found", error.getMessage());
        assertEquals("Available tools: tickets, users", error.getHint());
        assertEquals("nope", error.getToolName());
        assertEquals("q", error.getStatementId());
    }

    @Test void noToolsMeansNoHint() throws Exception {
        for (ToolProvider provider : new ToolProvider[] {null, (tool, args) -> null}) {
            var error = notFound(view(provider, "q = Query(\"nope\", {}, {rows: []})\nroot = TextContent(\"x\")"));
            assertEquals("Query tool \"nope\" not found", error.getMessage());
            assertNull(error.getHint());
        }
    }

    @Test void mutationResultCarriesTheHandlerMessage() throws Exception {
        var view = view(tools(), "m = Mutation(\"nope\", {})\n"
                + "root = Stack([Button(\"Go\", @Run(m)), TextContent(\"E: \" + m.error)])");
        fx(() -> ((Button) view.lookup(".button")).fire());
        settle(view);
        var error = notFound(view);
        assertEquals("Mutation tool \"nope\" not found", error.getMessage());
        assertEquals("Available tools: tickets, users", error.getHint());
        var texts = fx(() -> texts(view, new ArrayList<>()));
        assertTrue(texts.contains("E: [openui] No handler for tool \"nope\". Available: tickets, users"), texts::toString);
    }

    @Test void mapProviderServesItsTools() throws Exception {
        var provider = tools();
        assertEquals(List.of("tickets", "users"), List.copyOf(provider.toolNames()));
        assertNull(provider.call("nope", Map.of()));
        assertEquals(Map.of("rows", List.of()), provider.call("tickets", Map.of()).join());
        assertEquals(List.of(), List.copyOf(((ToolProvider) (tool, args) -> null).toolNames()));
    }

    private static List<String> texts(Node node, List<String> out) {
        if (node instanceof Labeled labeled && labeled.getText() != null) out.add(labeled.getText());
        if (node instanceof Text text && text.getText() != null) out.add(text.getText());
        if (node instanceof Parent parent) for (var child : parent.getChildrenUnmodifiable()) texts(child, out);
        return out;
    }
}
