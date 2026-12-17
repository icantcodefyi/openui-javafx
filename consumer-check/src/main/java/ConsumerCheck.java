import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;

public final class ConsumerCheck extends Application {
    @Override public void start(Stage stage) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        stage.setScene(new Scene(view, 320, 160));
        view.push("root = TextContent(\"He");
        view.flush();
        view.push("llo\")\n");
        view.finish();
        view.flush();
        view.applyCss();
        view.layout();
        if (view.isStreaming() || !view.getErrors().isEmpty()
                || view.lookup(".openui-placeholder") != null
                || view.lookupAll(".label").stream().noneMatch(node ->
                    node instanceof Label label && "Hello".equals(label.getText()))) {
            throw new IllegalStateException("Expected a Hello label, errors: " + view.getErrors());
        }
        System.out.println("Consumer check passed");
        Platform.runLater(Platform::exit);
    }
}
