package dev.openuifx.components;

import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIValues;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

/** {@link FxComponent#update} defaults to recreating the node, so a renderer can be one lambda. */
class LambdaComponentTest {
    @Test void lambdaRendererIsCreatedAgainWhenItsArgumentsChange() {
        runOnFxAndWait(() -> {
            var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend()
                    .add("Badge", OpenUIValues.object("""
                            {"type": "object", "properties": {"text": {"type": "string"}}, "required": ["text"]}
                            """), "Card.children")
                    .build();
            ComponentRegistry registry = StandardComponents.createRegistry();
            registry.register("Badge", (node, ctx) -> {
                var label = new Label(node.props().string("text"));
                label.getStyleClass().add("badge");
                return label;
            });
            var view = new OpenUIView(spec.library(), registry);
            new Scene(view, 400, 300);

            view.push("root = Card([Badge(\"Ne");
            view.flush();
            var first = (Label) view.lookup(".badge");
            assertEquals("Ne", first.getText());

            view.push("w\")])");
            view.flush();
            var second = (Label) view.lookup(".badge");
            assertEquals("New", second.getText());
            assertNotSame(first, second, "update returned false, so the node was created again");

            view.finish();
            view.flush();
            assertEquals("New", ((Label) view.lookup(".badge")).getText());
            assertTrue(view.getErrors().isEmpty());
        });
    }
}
