package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Scene;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class ImagePolicyAndWidthTest {
    private static final String URL = "https://example.com/photo.png";

    private static void withLoader(Consumer<List<String>> test) {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> loads = new ArrayList<>();
            ComponentSupport.clearImageCache();
            ComponentSupport.setImageLoader(url -> {
                loads.add(url);
                return new WritableImage(800, 300);
            });
            try {
                test.accept(loads);
            } finally {
                ComponentSupport.setImageLoader(null);
                ComponentSupport.clearImageCache();
            }
        });
    }

    private static OpenUIView view() {
        return new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
    }

    @Test
    void everyImageRespectsPolicyAndDefersUntilFinish() {
        withLoader(loads -> {
            for (String component : List.of(
                    "Image('alt', '%s')",
                    "ImageBlock('%s', 'alt')",
                    "ImageGallery([{src: '%s', alt: 'alt'}])",
                    "ContextCardBlock([ContextCardItem('id', 'title', 'body', 'gray', '%s')])",
                    "VisualCardBlock([VisualCardItem(BoldText('text', 'title'), 'id', '%s')])",
                    "ListBlock([ListItem('title', 'body', {src: '%s', alt: 'alt'})], 'image')",
                    "ImageText('%s', 'alt', 'title')",
                    "ImageTextLarge('%s', 'alt', 'title')",
                    "MarkDownRenderer('![alt](%s)')")) {
                loads.clear();
                ComponentSupport.clearImageCache();
                String program = "root = " + component.formatted(URL).replace('\'', '"');
                OpenUIView denied = view();
                denied.setUrlPolicy(url -> false);
                denied.setText(program);
                denied.flush();
                assertEquals(List.of(), loads, component);

                OpenUIView stream = view();
                int split = program.indexOf("photo.png");
                stream.push(program.substring(0, split));
                stream.flush();
                assertEquals(List.of(), loads, component);
                OpenUIView truncated = view();
                truncated.push(program.substring(0, split));
                truncated.finish();
                truncated.flush();
                assertEquals(List.of(), loads, component);

                stream.push(program.substring(split));
                stream.flush();
                // A Markdown image's URL is whole once its ")" arrives. Any other src argument may still
                // grow while the reply streams, as the left side of a "+", so it waits for the end.
                assertEquals(component.startsWith("MarkDownRenderer") ? List.of(URL) : List.of(), loads, component);
                stream.finish();
                stream.flush();
                assertEquals(List.of(URL), loads, component);
            }
        });
    }

    @Test
    void markdownImageShowsAccessibleAltUntilLoaded() {
        withLoader(loads -> {
            String program = "root = MarkDownRenderer(\"Before ![Peak](" + URL + ") after\")";
            OpenUIView denied = view();
            denied.setUrlPolicy(url -> false);
            denied.setText(program);
            denied.flush();
            Label fallback = inlineImage(denied);
            assertEquals("Peak", fallback.getText());
            assertNull(fallback.getGraphic());

            OpenUIView stream = view();
            stream.push(program);
            stream.flush();
            Label loaded = inlineImage(stream);
            assertNotNull(loaded.getGraphic(), "the URL is whole, so the image loads before the reply ends");
            stream.finish();
            stream.flush();
            loaded = inlineImage(stream);
            assertEquals(ContentDisplay.GRAPHIC_ONLY, loaded.getContentDisplay());
            assertEquals("Peak", assertInstanceOf(ImageView.class, loaded.getGraphic()).getAccessibleText());
        });
    }

    @Test
    void markdownImageLoadsMidStreamOnceItsUrlCloses() {
        withLoader(loads -> {
            String program = "root = Stack([TextContent(\"Look ![Peak](" + URL + ") and more text after it\"), "
                    + "MarkDownRenderer(\"![Ridge](" + URL + "?b) tail\")])";
            OpenUIView stream = view();
            int loadedAt = -1;
            for (int i = 0; i < program.length(); i += 2) {
                stream.push(program.substring(i, Math.min(program.length(), i + 2)));
                stream.flush();
                assertTrue(stream.isStreaming());
                for (String url : loads) assertTrue(url.equals(URL) || url.equals(URL + "?b"), "only whole URLs: " + loads);
                if (loadedAt < 0 && loads.contains(URL)) loadedAt = i;
            }
            assertTrue(loadedAt > 0 && loadedAt < program.indexOf("and more"), "loaded while the text streamed on");
            assertEquals(List.of(URL, URL + "?b"), loads);
            stream.finish();
            stream.flush();
            assertEquals(List.of(URL, URL + "?b"), loads, "finishing loads nothing again");
        });
    }

    private static Label inlineImage(OpenUIView view) {
        TextFlow flow = (TextFlow) view.lookup(".openui-textflow");
        assertEquals("Before ", ((Text) flow.getChildren().get(0)).getText());
        Label image = assertInstanceOf(Label.class, flow.getChildren().get(1));
        assertEquals("Peak", image.getAccessibleText());
        return image;
    }

    @Test
    void tabsTablesAndImagesFitNarrowViewport() {
        withLoader(loads -> {
            OpenUIView view = view();
            view.setText("""
                    root = Stack([
                      Tabs([TabItem("a", "First long heading", []), TabItem("b", "Second long heading", []),
                            TabItem("c", "Third long heading", []), TabItem("d", "Fourth long heading", [])]),
                      Table([Col("A", ["1"]), Col("B", ["2"]), Col("C", ["3"]), Col("D", ["4"]), Col("E", ["5"])]),
                      TextContent("| A | B | C | D | E |\\n|---|---|---|---|---|\\n|1|2|3|4|5|"),
                      ImageBlock("%s"), Image("alt", "%s")
                    ])
                    """.formatted(URL, URL));
            view.flush();
            ScrollPane scroll = new ScrollPane(view);
            scroll.setFitToWidth(true);
            new Scene(scroll, 360, 400);
            scroll.applyCss();
            scroll.layout();
            double width = scroll.getViewportBounds().getWidth();
            assertTrue(width > 0 && width <= 360);
            assertTrue(view.minWidth(-1) <= width);
            assertTrue(view.getWidth() <= width);
            var tabs = view.lookupAll(".openui-tabs-bar > .button");
            assertEquals(4, tabs.size());
            assertTrue(tabs.stream().anyMatch(tab -> tab.getLayoutY() > tab.getBoundsInLocal().getHeight()));
            assertEquals(2, view.lookupAll(".openui-sideways-scroll").size());
            var frames = view.lookupAll(".openui-image-frame");
            assertEquals(2, frames.size());
            for (var node : frames) {
                StackPane frame = (StackPane) node;
                ImageView image = (ImageView) frame.lookup("ImageView");
                assertTrue(image.isPreserveRatio());
                assertTrue(image.getFitWidth() > 0 && image.getFitWidth() <= frame.getWidth());
            }
        });
    }
}
