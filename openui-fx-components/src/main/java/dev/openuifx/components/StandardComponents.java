package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.components.buttons.ButtonComponents;
import dev.openuifx.components.cards.CardComponents;
import dev.openuifx.components.charts.ChartComponents;
import dev.openuifx.components.content.ContentComponents;
import dev.openuifx.components.display.DisplayComponents;
import dev.openuifx.components.forms.FormComponents;
import dev.openuifx.components.layout.LayoutComponents;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.tables.TableComponents;

import java.net.URL;
import java.util.List;
import java.util.Objects;

/**
 * JavaFX renderers for all 82 components of the OpenUI standard library.
 *
 * <p>Most apps need one line:
 * <pre>{@code
 * OpenUIView view = StandardComponents.createView();
 * stage.setScene(new Scene(view, 640, 480));
 * view.push(chunk);   // from any thread, once per model delta
 * view.finish();
 * }</pre>
 *
 * <p>To replace or add a renderer, start from {@link #createRegistry()}:
 * <pre>{@code
 * ComponentRegistry registry = StandardComponents.createRegistry();
 * registry.register("Rating", new RatingComponent());
 * OpenUIView view = new OpenUIView(spec.library(), registry);
 * }</pre>
 */
public final class StandardComponents {

    /** Exact resource path for the bundled Light + Dark JavaFX stylesheet. */
    public static final String STYLESHEET_RESOURCE = "/dev/openuifx/components/openui-fx-components.css";

    /** All 82 component names from the upstream OpenUI Standard Library (openuiLibrary.tsx). */
    public static final List<String> ALL_COMPONENT_NAMES = List.of(
            // Layout (10)
            "Stack", "Tabs", "TabItem", "Accordion", "AccordionItem",
            "Steps", "StepsItem", "Carousel", "Separator", "Modal",
            // Content (11)
            "Card", "CardHeader", "TextContent", "MarkDownRenderer", "Callout",
            "TextCallout", "Image", "ImageBlock", "ImageGallery", "CodeBlock", "InlineHeader",
            // Tables (3)
            "Table", "Col", "EditableTable",
            // Charts 2D (6)
            "BarChart", "LineChart", "AreaChart", "RadarChart", "HorizontalBarChart", "Series",
            // Charts 1D (4)
            "PieChart", "RadialChart", "SingleStackedBarChart", "Slice",
            // Charts Scatter (3)
            "ScatterChart", "ScatterSeries", "Point",
            // Forms (19)
            "Form", "FormControl", "Label", "Input", "TextArea",
            "Select", "SelectItem", "DatePicker", "Slider",
            "CheckBoxGroup", "CheckBoxItem", "RadioGroup", "RadioItem",
            "SwitchGroup", "SwitchItem", "Chips", "ChipItem", "OptionCards", "OptionCard",
            // Buttons (3)
            "Button", "Buttons", "IconButton",
            // Data Display (6)
            "TagBlock", "Tag", "Icon", "EntityList", "ListBlock", "ListItem",
            // Cards & Card Building Blocks (17)
            "SnippetCardBlock", "SnippetCardItem",
            "OverviewCardBlock", "OverviewCardItem",
            "ContextCardBlock", "ContextCardItem",
            "CompositeCardBlock", "CompositeCardItem",
            "VisualCardBlock", "VisualCardItem",
            "Text", "BoldText", "IconText", "ImageText", "ImageTextLarge",
            "MetricIndicatorInline", "MetricIndicatorWithStrikethrough"
    );

    private StandardComponents() {}

    /**
     * Registers all 82 standard OpenUI components into the given registry and returns it.
     */
    public static ComponentRegistry registerAll(ComponentRegistry registry) {
        Objects.requireNonNull(registry, "registry must not be null");
        ComponentFonts.ensureLoaded();
        LayoutComponents.register(registry);
        ContentComponents.register(registry);
        TableComponents.register(registry);
        ChartComponents.register(registry);
        FormComponents.register(registry);
        ButtonComponents.register(registry);
        DisplayComponents.register(registry);
        CardComponents.register(registry);
        return registry;
    }

    /**
     * Returns a new {@link ComponentRegistry} pre-populated with all 82 standard components.
     */
    public static ComponentRegistry createRegistry() {
        return registerAll(new ComponentRegistry());
    }

    /**
     * Creates a view that parses the standard library and renders it with these components.
     * Same as {@code new OpenUIView(StandardLibrary.load(), createRegistry())}.
     *
     * @return a new, empty view; call it on the JavaFX application thread
     * @since 0.4.5
     */
    public static OpenUIView createView() {
        return new OpenUIView(StandardLibrary.load(), createRegistry());
    }

    /**
     * Returns the external URL string for {@code openui-fx-components.css}, ready for
     * {@code scene.getStylesheets().add(StandardComponents.stylesheetUrl())}.
     */
    public static String stylesheetUrl() {
        ComponentFonts.ensureLoaded();
        URL url = StandardComponents.class.getResource(STYLESHEET_RESOURCE);
        if (url == null) {
            throw new IllegalStateException("Missing stylesheet resource: " + STYLESHEET_RESOURCE);
        }
        return url.toExternalForm();
    }
}
