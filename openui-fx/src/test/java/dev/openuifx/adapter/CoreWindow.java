package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.api.*;
import javafx.scene.Node;
import javafx.scene.control.Label;

/** Narrow bridge to the existing JavaFX fixture stage for upstream tests. */
public final class CoreWindow implements AutoCloseable {
    private final FxHarness app = new FxHarness();
    public final OpenUIView view = app.view;

    public static CoreWindow open() throws Exception { return FxHarness.fx(CoreWindow::new); }
    private CoreWindow() {}
    public void run(Runnable action) throws Exception { FxHarness.fx(action); }
    public void load(String source) { app.load(source); }
    public void click(String id) { app.click(id); view.flush(); }
    public Node find(String id) { return app.find(id); }
    public String text() { return ((Label) find("t")).getText(); }
    public void remount() { app.stage.hide(); app.stage.show(); view.flush(); }
    public void close() throws Exception { run(app::close); }

    public Object binding() {
        var props = (Props) find("field").getUserData();
        return view.getState().get(props.binding("value").stateName());
    }

    public void failText() {
        app.registry.register("Text", new FxComponent() {
            public Node create(UINode ui, RenderContext ctx) { throw new IllegalStateException("boom"); }
            public boolean update(Node existing, UINode ui, RenderContext ctx) { return false; }
        });
    }
}
