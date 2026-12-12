package dev.openuifx.components;

import dev.openuifx.api.ComponentRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies exact 82/82 coverage of the upstream OpenUI Standard Library (openuiLibrary.tsx).
 */
class StandardComponentsCoverageTest {

    // Exact 82 component names from packages/react-ui/src/genui-lib/openuiLibrary.tsx
    private static final List<String> UPSTREAM_82 = List.of(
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
            // Cards & Building Blocks (17)
            "SnippetCardBlock", "SnippetCardItem",
            "OverviewCardBlock", "OverviewCardItem",
            "ContextCardBlock", "ContextCardItem",
            "CompositeCardBlock", "CompositeCardItem",
            "VisualCardBlock", "VisualCardItem",
            "Text", "BoldText", "IconText", "ImageText", "ImageTextLarge",
            "MetricIndicatorInline", "MetricIndicatorWithStrikethrough"
    );

    @Test
    void registersAll82StandardComponents() {
        assertEquals(82, UPSTREAM_82.size(), "Sanity check: upstream OpenUI library has 82 components");
        ComponentRegistry registry = StandardComponents.registerAll(new ComponentRegistry());

        Set<String> registered = new TreeSet<>(registry.all().keySet());
        Set<String> expected = new TreeSet<>(UPSTREAM_82);

        Set<String> missing = new TreeSet<>(expected);
        missing.removeAll(registered);
        Set<String> unexpected = new TreeSet<>(registered);
        unexpected.removeAll(expected);

        assertTrue(missing.isEmpty(), "Missing components: " + missing);
        assertTrue(unexpected.isEmpty(), "Unexpected extra components: " + unexpected);
        assertEquals(82, registry.all().size());
    }

    @Test
    void bundledStylesheetResourceExists() {
        String url = StandardComponents.stylesheetUrl();
        assertNotNull(url);
        assertTrue(url.endsWith("openui-fx-components.css"), "Unexpected stylesheet URL: " + url);
    }
}
