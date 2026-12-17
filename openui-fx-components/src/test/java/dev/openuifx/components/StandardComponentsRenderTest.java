package dev.openuifx.components;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.UINode;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.scene.Node;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Instantiates EVERY SINGLE ONE of the 82 standard OpenUI components with representative
 * props and verifies both {@code create(...)} and in-place {@code update(...)}.
 */
class StandardComponentsRenderTest {

    private static ComponentRegistry registry;
    private static final ActionRef SAMPLE_ACTION = () -> "ToAssistant(\"Run\")";

    @BeforeAll
    static void init() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    static Stream<String> allComponentNames() {
        return StandardComponents.ALL_COMPONENT_NAMES.stream();
    }

    @ParameterizedTest(name = "Component [{index}] {0} creates and updates in place")
    @MethodSource("allComponentNames")
    void createsAndUpdatesEveryComponentInPlace(String type) {
        verifySample(registry, type);
    }

    @ParameterizedTest
    @ValueSource(strings = {"FollowUpBlock", "FollowUpItem", "SectionBlock", "SectionItem"})
    void chatComponentsCreateAndUpdateInPlace(String type) {
        verifySample(ChatComponents.createRegistry(), type);
    }

    private void verifySample(ComponentRegistry registry, String type) {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("testForm");
            ctx.state.put("showModal", true);
            ctx.state.put("showToast", true);
            ctx.state.put("name", "Ada");

            FxComponent component = registry.get(type).orElseThrow();
            UINode sample = buildSampleNode(type);
            assertEquals(type, sample.type());

            Node created = component.create(sample, ctx);
            assertNotNull(created, "create() returned null for " + type);

            boolean updatedInPlace = component.update(created, sample, ctx);
            assertTrue(updatedInPlace, "update() should patch in place for same-variant props on " + type);
        });
    }

    private static UINode ui(String type, String key, Object... kv) {
        return new UINode(type, key, MapProps.of(kv));
    }

    static UINode buildSampleNode(String type) {
        UINode txt = ui("TextContent", "t1", "text", "Hello OpenUI", "size", "default");
        UINode icon = ui("Icon", "ic1", "name", "rocket", "category", "dev");
        UINode tag = ui("Tag", "tg1", "text", "Active", "icon", icon, "size", "sm", "variant", "success");
        UINode btn = ui("Button", "b1", "label", "Submit", "action", SAMPLE_ACTION, "variant", "primary", "type", "normal", "size", "medium");
        UINode btns = ui("Buttons", "bs1", "buttons", List.of(btn), "direction", "row");
        UINode inlineText = ui("Text", "it1", "variant", "text", "value", "Revenue", "subtext", "Monthly", "size", "sm");
        UINode boldText = ui("BoldText", "bt1", "variant", "number", "value", "$42,800", "subtext", "+12%", "subtextVariant", "metric", "size", "md");
        UINode iconText = ui("IconText", "ict1", "icon", icon, "iconVariant", "soft", "iconSize", "m", "title", "Latency", "subtitle", "p95", "bold", true, "layout", "horizontal");
        UINode imageText = ui("ImageText", "imt1", "src", "", "alt", "Avatar", "title", "Kyoto", "subtitle", "Japan", "bold", true, "layout", "horizontal", "imageSize", 36);
        UINode metricInline = ui("MetricIndicatorInline", "mi1", "value", "99.98%", "subtext", "30d SLA", "trend", Map.of("direction", "up", "value", 0.4));
        UINode metricStrike = ui("MetricIndicatorWithStrikethrough", "ms1", "value", "$199", "subtext", "Limited offer", "previousValue", "$249", "trend", Map.of("direction", "down", "value", 20));
        UINode series = ui("Series", "ser1", "category", "Requests", "values", List.of(120, 180, 150, 240));
        UINode slice = ui("Slice", "sl1", "category", "Organic", "value", 55);
        UINode pt1 = ui("Point", "p1", "x", 10, "y", 25, "z", 4);
        UINode pt2 = ui("Point", "p2", "x", 20, "y", 42, "z", 8);
        UINode scatterSeries = ui("ScatterSeries", "ss1", "name", "Cluster A", "points", List.of(pt1, pt2));
        UINode input = ui("Input", "in1", "name", "email", "placeholder", "you@example.com", "type", "email", "rules", Map.of("required", true), "value", new Binding("name"));
        UINode fc = ui("FormControl", "fc1", "label", "Email", "input", input, "hint", "We never spam");

        return switch (type) {
            case "FollowUpBlock" -> ui(type, "suggestions", "items", List.of(buildSampleNode("FollowUpItem")));
            case "FollowUpItem" -> ui(type, "suggestion", "text", "Compare the options");
            case "SectionBlock" -> ui(type, "sections", "sections", List.of(buildSampleNode("SectionItem")));
            case "SectionItem" -> ui(type, "section", "value", "intro", "trigger", "Introduction", "content", List.of(txt));
            // Layout (10)
            case "Stack" -> ui("Stack", "k", "children", List.of(txt), "direction", "column", "gap", "m", "align", "stretch", "justify", "start", "wrap", false);
            case "TabItem" -> ui("TabItem", "ti1", "value", "overview", "trigger", "Overview", "content", List.of(txt));
            case "Tabs" -> ui("Tabs", "k", "items", List.of(
                    ui("TabItem", "ti1", "value", "overview", "trigger", "Overview", "content", List.of(txt)),
                    ui("TabItem", "ti2", "value", "details", "trigger", "Details", "content", List.of(tag))
            ));
            case "AccordionItem" -> ui("AccordionItem", "ai1", "value", "s1", "trigger", "Section 1", "content", List.of(txt));
            case "Accordion" -> ui("Accordion", "k", "items", List.of(
                    ui("AccordionItem", "ai1", "value", "s1", "trigger", "FAQ 1", "content", List.of(txt))
            ));
            case "StepsItem" -> ui("StepsItem", "st1", "title", "Install", "details", "Run `./gradlew :examples:run`");
            case "Steps" -> ui("Steps", "k", "items", List.of(
                    ui("StepsItem", "st1", "title", "Clone", "details", "Clone repo"),
                    ui("StepsItem", "st2", "title", "Run", "details", "Launch playground")
            ));
            case "Carousel" -> ui("Carousel", "k", "children", List.of(List.of(txt), List.of(tag)), "variant", "card");
            case "Separator" -> ui("Separator", "k", "orientation", "horizontal", "decorative", true);
            case "Modal" -> ui("Modal", "k", "title", "Confirm", "open", new Binding("showModal"), "children", List.of(txt), "size", "md");

            // Content (11)
            case "Card" -> ui("Card", "k", "children", List.of(txt), "variant", "card", "direction", "column", "gap", "m");
            case "CardHeader" -> ui("CardHeader", "k", "title", "Dashboard", "subtitle", "Live metrics");
            case "TextContent" -> txt;
            case "MarkDownRenderer" -> ui("MarkDownRenderer", "k", "textMarkdown", "## Heading\n**Bold** and `code`\n- Item 1\n- Item 2", "variant", "card");
            case "Callout" -> ui("Callout", "k", "variant", "success", "title", "Saved", "description", "Changes synced.", "visible", new Binding("showToast"));
            case "TextCallout" -> ui("TextCallout", "k", "variant", "info", "title", "Note", "description", "Streaming active");
            case "Image" -> ui("Image", "k", "alt", "Sample photo", "src", "");
            case "ImageBlock" -> ui("ImageBlock", "k", "src", "", "alt", "Hero banner");
            case "ImageGallery" -> ui("ImageGallery", "k", "images", List.of(Map.of("src", "", "alt", "One", "details", "Detail")));
            case "CodeBlock" -> ui("CodeBlock", "k", "language", "java", "codeString", "System.out.println(\"Hello\");");
            case "InlineHeader" -> ui("InlineHeader", "k", "heading", "Services", "description", "Production cluster");

            // Tables (3)
            case "Col" -> ui("Col", "c1", "label", "Service", "data", List.of("api", "web"), "type", "string");
            case "Table" -> ui("Table", "k", "columns", List.of(
                    ui("Col", "c1", "label", "Service", "data", List.of("api", "web"), "type", "string"),
                    ui("Col", "c2", "label", "RPS", "data", List.of(1240, 890), "type", "number"),
                    ui("Col", "c3", "label", "Status", "data", List.of(tag, tag), "type", "action")
            ));
            case "EditableTable" -> ui("EditableTable", "k",
                    "name", "permissions",
                    "columns", List.of(
                            Map.of("type", "text", "key", "role", "header", "Role"),
                            Map.of("type", "select", "key", "level", "header", "Access",
                                    "options", List.of(Map.of("value", "read", "label", "Read"), Map.of("value", "write", "label", "Write")))
                    ),
                    "data", List.of(Map.of("id", "r1", "values", List.of("Admin", "write"))));

            // Charts (13)
            case "Series" -> series;
            case "BarChart" -> ui("BarChart", "k", "labels", List.of("Q1", "Q2", "Q3", "Q4"), "series", List.of(series), "variant", "grouped", "xLabel", "Quarter", "yLabel", "Count", "height", 240);
            case "LineChart" -> ui("LineChart", "k", "labels", List.of("Mon", "Tue", "Wed", "Thu"), "series", List.of(series), "variant", "natural", "xLabel", "Day", "yLabel", "RPS", "height", 240);
            case "AreaChart" -> ui("AreaChart", "k", "labels", List.of("Jan", "Feb", "Mar", "Apr"), "series", List.of(series), "variant", "linear", "height", 240);
            case "RadarChart" -> ui("RadarChart", "k", "labels", List.of("Speed", "Reliability", "UX", "Cost"), "series", List.of(series));
            case "HorizontalBarChart" -> ui("HorizontalBarChart", "k", "labels", List.of("US", "EU", "APAC", "LATAM"), "series", List.of(series), "variant", "grouped");
            case "Slice" -> slice;
            case "PieChart" -> ui("PieChart", "k", "labels", List.of("Organic", "Paid", "Direct"), "values", List.of(55, 30, 15), "variant", "donut", "appearance", "circular");
            case "RadialChart" -> ui("RadialChart", "k", "labels", List.of("CPU", "Memory", "Disk"), "values", List.of(68, 82, 44));
            case "SingleStackedBarChart" -> ui("SingleStackedBarChart", "k", "labels", List.of("OK", "Warn", "Err"), "values", List.of(85, 10, 5));
            case "Point" -> pt1;
            case "ScatterSeries" -> scatterSeries;
            case "ScatterChart" -> ui("ScatterChart", "k", "datasets", List.of(scatterSeries), "xLabel", "Latency", "yLabel", "Throughput");

            // Forms (19)
            case "Form" -> ui("Form", "k", "name", "booking", "buttons", btns, "fields", List.of(fc));
            case "FormControl" -> fc;
            case "Label" -> ui("Label", "k", "text", "Full Name");
            case "Input" -> input;
            case "TextArea" -> ui("TextArea", "k", "name", "notes", "placeholder", "Special requests", "rows", 3);
            case "SelectItem" -> ui("SelectItem", "si1", "value", "sfo", "label", "San Francisco (SFO)");
            case "Select" -> ui("Select", "k", "name", "origin", "items", List.of(
                    ui("SelectItem", "si1", "value", "sfo", "label", "San Francisco"),
                    ui("SelectItem", "si2", "value", "nrt", "label", "Tokyo Narita")
            ), "placeholder", "Choose airport", "size", "medium");
            case "DatePicker" -> ui("DatePicker", "k", "name", "depart", "mode", "single");
            case "Slider" -> ui("Slider", "k", "name", "budget", "variant", "discrete", "min", 100, "max", 2000, "step", 100, "defaultValue", List.of(800), "label", "Max Budget");
            case "CheckBoxItem" -> ui("CheckBoxItem", "cbi1", "label", "Wi-Fi", "description", "In-flight internet", "name", "wifi", "defaultChecked", true);
            case "CheckBoxGroup" -> ui("CheckBoxGroup", "k", "name", "extras", "items", List.of(
                    ui("CheckBoxItem", "cbi1", "label", "Wi-Fi", "description", "High speed", "name", "wifi", "defaultChecked", true)
            ));
            case "RadioItem" -> ui("RadioItem", "ri1", "label", "Window", "description", "Great view", "value", "window");
            case "RadioGroup" -> ui("RadioGroup", "k", "name", "seat", "items", List.of(
                    ui("RadioItem", "ri1", "label", "Window", "description", "View", "value", "window"),
                    ui("RadioItem", "ri2", "label", "Aisle", "description", "Easy exit", "value", "aisle")
            ), "defaultValue", "window");
            case "SwitchItem" -> ui("SwitchItem", "swi1", "label", "Alerts", "description", "Email notifications", "name", "alerts", "defaultChecked", true);
            case "SwitchGroup" -> ui("SwitchGroup", "k", "name", "prefs", "items", List.of(
                    ui("SwitchItem", "swi1", "label", "Alerts", "description", "Email notifications", "name", "alerts", "defaultChecked", true)
            ), "variant", "card");
            case "ChipItem" -> ui("ChipItem", "chi1", "value", "fast", "label", "Direct only", "icon", icon);
            case "Chips" -> ui("Chips", "k", "name", "filters", "type", "multiple", "items", List.of(
                    ui("ChipItem", "chi1", "value", "fast", "label", "Direct only", "icon", icon),
                    ui("ChipItem", "chi2", "value", "bag", "label", "Free bag")
            ), "defaultValue", List.of("fast"));
            case "OptionCard" -> ui("OptionCard", "oc1", "value", "business", "title", "Business", "subtitle", "Lie-flat seat", "topContent", icon);
            case "OptionCards" -> ui("OptionCards", "k", "name", "cabin", "type", "single", "items", List.of(
                    ui("OptionCard", "oc1", "value", "economy", "title", "Economy", "subtitle", "Standard", "topContent", icon),
                    ui("OptionCard", "oc2", "value", "business", "title", "Business", "subtitle", "Lie-flat", "topContent", icon)
            ), "defaultValue", "business");

            // Buttons (3)
            case "Button" -> btn;
            case "Buttons" -> btns;
            case "IconButton" -> ui("IconButton", "k", "name", "Refresh", "icon", icon, "action", SAMPLE_ACTION, "variant", "secondary", "size", "medium", "shape", "circle");

            // Display (6)
            case "Icon" -> icon;
            case "Tag" -> tag;
            case "TagBlock" -> ui("TagBlock", "k", "tags", List.of("JavaFX", "OpenUI", "Native"), "size", "sm");
            case "EntityList" -> ui("EntityList", "k",
                    "header", Map.of("left", "Metric", "right", "Value"),
                    "rows", List.of(Map.of("left", "Uptime", "right", "99.99%", "rightVariant", "number")),
                    "footer", Map.of("left", "Total", "right", "100%", "rightVariant", "number"),
                    "size", "default");
            case "ListItem" -> ui("ListItem", "li1", "title", "Step One", "subtitle", "Details", "actionLabel", "Open", "action", SAMPLE_ACTION);
            case "ListBlock" -> ui("ListBlock", "k", "items", List.of(
                    ui("ListItem", "li1", "title", "First", "subtitle", "Sub", "actionLabel", "Go", "action", SAMPLE_ACTION)
            ), "variant", "number", "size", "default");

            // Cards & building blocks (17)
            case "Text" -> inlineText;
            case "BoldText" -> boldText;
            case "IconText" -> iconText;
            case "ImageText" -> imageText;
            case "ImageTextLarge" -> ui("ImageTextLarge", "k", "src", "", "alt", "Banner", "title", "Mac Studio", "subtitle", "M4 Ultra", "bold", true);
            case "MetricIndicatorInline" -> metricInline;
            case "MetricIndicatorWithStrikethrough" -> metricStrike;
            case "SnippetCardItem" -> ui("SnippetCardItem", "sci1", "id", "1", "lhs", iconText, "rhs", boldText);
            case "SnippetCardBlock" -> ui("SnippetCardBlock", "k", "items", List.of(
                    ui("SnippetCardItem", "sci1", "id", "1", "lhs", iconText, "rhs", boldText),
                    ui("SnippetCardItem", "sci2", "id", "2", "lhs", imageText, "rhs", inlineText)
            ), "layout", "grid");
            case "OverviewCardItem" -> ui("OverviewCardItem", "oci1", "id", "1", "top", iconText, "bottom", metricInline);
            case "OverviewCardBlock" -> ui("OverviewCardBlock", "k", "items", List.of(
                    ui("OverviewCardItem", "oci1", "id", "1", "top", iconText, "bottom", metricInline),
                    ui("OverviewCardItem", "oci2", "id", "2", "top", inlineText, "bottom", metricInline)
            ), "layout", "grid");
            case "ContextCardItem" -> ui("ContextCardItem", "cci1", "id", "1", "title", tag, "body", "Highlights for **Q4**", "bgColor", "gray");
            case "ContextCardBlock" -> ui("ContextCardBlock", "k", "items", List.of(
                    ui("ContextCardItem", "cci1", "id", "1", "title", "Summary", "body", "Steady growth"),
                    ui("ContextCardItem", "cci2", "id", "2", "title", tag, "body", "All green", "bgColor", "gray")
            ), "layout", "grid");
            case "CompositeCardItem" -> {
                Map<String, Object> footer = new LinkedHashMap<>();
                footer.put("price", metricStrike);
                footer.put("button", btn);
                yield ui("CompositeCardItem", "comp1", "id", "1", "header", iconText, "body", List.of(boldText, metricInline), "footer", footer);
            }
            case "CompositeCardBlock" -> {
                Map<String, Object> footer = new LinkedHashMap<>();
                footer.put("price", metricStrike);
                footer.put("button", btn);
                yield ui("CompositeCardBlock", "k", "items", List.of(
                        ui("CompositeCardItem", "comp1", "id", "1", "header", iconText, "body", List.of(boldText), "footer", footer),
                        ui("CompositeCardItem", "comp2", "id", "2", "header", imageText, "body", List.of(inlineText), "footer", footer)
                ), "layout", "grid");
            }
            case "VisualCardItem" -> ui("VisualCardItem", "vci1", "body", boldText, "id", "1", "bgImageSrc", "", "tag", tag, "bgImageAlt", "Photo");
            case "VisualCardBlock" -> ui("VisualCardBlock", "k", "items", List.of(
                    ui("VisualCardItem", "vci1", "body", boldText, "id", "1", "tag", tag),
                    ui("VisualCardItem", "vci2", "body", boldText, "id", "2")
            ), "layout", "grid");

            default -> throw new IllegalStateException("No sample fixture for " + type);
        };
    }
}
