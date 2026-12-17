import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.text.Text;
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
                || view.lookupAll("*").stream().noneMatch(node -> "Hello".equals(node.getAccessibleText())
                    || node instanceof Labeled labeled && "Hello".equals(labeled.getText())
                    || node instanceof Text text && "Hello".equals(text.getText()))) {
            throw new IllegalStateException("Expected the text Hello, errors: " + view.getErrors());
        }
        System.out.println("Consumer check passed");
        Platform.runLater(Platform::exit);
    }
}
