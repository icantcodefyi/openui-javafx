package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.api.*;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

public final class FxHarness implements AutoCloseable {
    static {
        Platform.startup(() -> {});
        Platform.setImplicitExit(false);
    }

    public static <T> T fx(Callable<T> operation) throws Exception {
        var task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    public static void fx(Runnable operation) throws Exception {
        fx(() -> { operation.run(); return null; });
    }

    public final List<Map<String, Object>> events = new ArrayList<>();
    public final List<Map<String, Object>> calls = new ArrayList<>();
    public final Map<String, Object> responses = new HashMap<>();
    public final ComponentRegistry registry = new ComponentRegistry();
    public final OpenUIView view;
    public final Stage stage = new Stage();
    int frames;

    public FxHarness() {
        registry.register("Stack", new Box()).register("Card", new Box()).register("Form", new Box())
                .register("Input", new Input()).register("Button", new Click())
                .register("Text", new Text()).register("Metric", new Text());
        view = new OpenUIView(Fixtures.LIBRARY, registry);
        view.setActionListener(event -> {
            var actual = new HashMap<String, Object>();
            actual.put("type", event.type());
            actual.put("humanFriendlyMessage", event.humanFriendlyMessage());
            actual.put("params", event.params());
            actual.put("formName", event.formName());
            actual.put("formState", event.formState());
            events.add(actual);
        });
        view.setToolProvider((tool, args) -> {
            if (!responses.containsKey(tool)) return null;
            var call = Map.<String, Object>of("tool", tool, "args", args);
            if (calls.isEmpty() || !call.equals(calls.get(calls.size() - 1))) calls.add(call);
            return CompletableFuture.completedFuture(responses.get(tool));
        });
        stage.setScene(new Scene(new ScrollPane(view), 400, 210));
        stage.show();
    }

    public void load(String text) {
        view.setText(text);
        view.flush();
    }

    public Node find(String statement) {
        Node node = view.lookup("#" + statement);
        assertNotNull(node, () -> "Missing " + statement + " " + view.getErrors());
        assertSame(stage.getScene(), node.getScene());
        return node;
    }

    public void click(String id) { ((Button) find(id)).fire(); }
    public void type(String id, String text) { ((TextField) find(id)).setText(text); }

    /** Drain already-completed mock tool callbacks and their subsequent render. */
    public void settle() throws Exception {
        fx(view::flush);
        fx(view::flush);
    }

    public void close() {
        view.reset();
        view.flush();
        stage.close();
    }

    private abstract static class Renderer implements FxComponent {
        abstract Node make(RenderContext ctx);

        public Node create(UINode ui, RenderContext ctx) {
            var node = make(ctx);
            node.setId(ui.key().substring(ui.key().lastIndexOf('#') + 1));
            update(node, ui, ctx);
            return node;
        }
    }

    private class Box extends Renderer {
        Node make(RenderContext ctx) { return new VBox(); }
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            if (ui.key().startsWith("root#") && !ui.key().contains(".")) frames++;
            var children = ((VBox) existing).getChildren();
            var nodes = ui.props().children("children").stream().map(ctx::render).toList();
            for (int i = 0; i < nodes.size(); i++) {
                Node node = nodes.get(i);
                if (i < children.size() && node == children.get(i)) continue;
                children.remove(node);
                children.add(i, node);
            }
            children.remove(nodes.size(), children.size());
            return true;
        }
    }

    private static class Text extends Renderer {
        Node make(RenderContext ctx) { return new Label(); }
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            ((Label) existing).setText(ui.type().equals("Metric") ? String.valueOf(ui.props().raw("value"))
                    : ui.props().string("text"));
            return true;
        }
    }

    private static class Input extends Renderer {
        Node make(RenderContext ctx) {
            var input = new TextField();
            input.textProperty().addListener((obs, old, text) -> {
                if (input.getProperties().containsKey("syncing")) return;
                var props = (Props) input.getUserData();
                var binding = props.binding("value");
                if (binding != null) ctx.write(binding, text);
                else ctx.form().setValue(props.string("name"), text);
            });
            return input;
        }
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            var input = (TextField) existing;
            var p = ui.props();
            input.setUserData(p);
            String name = p.string("name");
            ctx.form().registerField(name, p.raw("rules"));
            var binding = p.binding("value");
            var value = binding == null ? ctx.form().value(name) : ctx.read(binding);
            String text = Objects.toString(value, "");
            if (!text.equals(input.getText())) {
                input.getProperties().put("syncing", true);
                input.setText(text);
                input.getProperties().remove("syncing");
            }
            input.setPromptText(ctx.form().error(name));
            return true;
        }
    }

    private static class Click extends Renderer {
        Node make(RenderContext ctx) { return new Button(); }
        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            var button = (Button) existing;
            button.setText(ui.props().string("label"));
            button.setOnAction(e -> ctx.dispatch(ui.props().action("action")));
            return true;
        }
    }
}
