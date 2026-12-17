package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Scene;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/** The renderer prints the text and numbers the model wrote, as react-ui does, in any default locale. */
class ModelTextTest {
    private static List<String> render(String program) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view, 960, 1400);
        view.push(program);
        view.finish();
        view.flush();
        view.applyCss();
        view.layout();
        return StreamingFidelityTest.visibleText(view).stream()
                .filter(s -> !s.startsWith("a11y:") && !s.startsWith("help:")).toList();
    }

    @Test
    void labelsKeepTheModelsCasing() {
        FxTestSupport.runOnFxAndWait(() -> {
            var text = render("""
                    root = Stack([tbl, chart, tags, form])
                    tbl = Table([Col("iPhone model", ["13 mini"]), Col("Straße and kWh", [1])])
                    chart = BarChart(["Q1"], [Series("Latency", [12])], "grouped", "Quarter", "ms")
                    tags = TagBlock(["eBay", "macOS"])
                    form = Form("f", Buttons([Button("Send")]), [FormControl("Your e-mail", Input("email"))])
                    """);
            for (String expected : List.of("iPhone model", "Straße and kWh", "ms", "eBay", "macOS", "Your e-mail")) {
                assertTrue(text.contains(expected), () -> expected + " in " + text);
            }
            for (String changed : List.of("IPHONE MODEL", "STRASSE AND KWH", "MS", "EBAY", "MACOS", "YOUR E-MAIL")) {
                assertFalse(text.contains(changed), () -> changed + " in " + text);
            }
        });
    }

    @Test
    void tableNumbersPrintAsJavaScriptDoesInAnyLocale() {
        Locale previous = Locale.getDefault();
        try {
            for (Locale locale : List.of(Locale.US, Locale.GERMANY, Locale.forLanguageTag("ar-SA-u-nu-arab"))) {
                Locale.setDefault(locale);
                FxTestSupport.runOnFxAndWait(() -> {
                    var text = render("""
                            root = Table([Col("Year", [2024, 1200.5, 0.125, 1e21, -0], "number"), Col("Label", [7, 2.50])])
                            """);
                    for (String expected : List.of("2024", "1200.5", "0.125", "1e+21", "0", "7", "2.5")) {
                        assertTrue(text.contains(expected), () -> locale + ": " + expected + " in " + text);
                    }
                    for (String changed : List.of("2,024", "2.024", "1.200,50", "1,200.50", "0.13", "0,13", "7.0", "2024.0")) {
                        assertFalse(text.contains(changed), () -> locale + ": " + changed + " in " + text);
                    }
                });
            }
        } finally {
            Locale.setDefault(previous);
        }
    }
}
