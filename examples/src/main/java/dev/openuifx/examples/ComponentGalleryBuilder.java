package dev.openuifx.examples;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Provides OpenUI Lang showcase programs covering all 82 standard library components
 * organized by category for the Playground's Component Gallery mode.
 */
public final class ComponentGalleryBuilder {

    private ComponentGalleryBuilder() {}

    public static Map<String, String> categories() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("All 82 Overview", all82SummaryProgram());
        map.put("Layout (10)", layoutGallery());
        map.put("Content (11)", contentGallery());
        map.put("Tables (3)", tablesGallery());
        map.put("Charts (13)", chartsGallery());
        map.put("Forms (19)", formsGallery());
        map.put("Buttons & Display (9)", buttonsDisplayGallery());
        map.put("Cards & Primitives (17)", cardsGallery());
        return map;
    }

    private static String all82SummaryProgram() {
        return """
                root = Stack([intro, counts, tabs], "column", "l")

                intro = Card([
                  CardHeader("OpenUI JavaFX — 82 / 82 Component Gallery", "Every component in the OpenUI standard library rendered natively with JavaFX 21 (zero WebView)"),
                  TagBlock(["Layout (10)", "Content (11)", "Tables (3)", "Charts (13)", "Forms (19)", "Buttons (3)", "Display (6)", "Cards (17)"], "sm")
                ], "card")

                counts = OverviewCardBlock([
                  OverviewCardItem("c1", IconText(Icon("layers", "dev"), "soft", "m", "Standard Library", "Exact schema coverage", true), MetricIndicatorInline("82 / 82", "100% parity", {direction: "up", value: 100})),
                  OverviewCardItem("c2", IconText(Icon("zap", "dev"), "success", "m", "Zero WebView", "Pure JavaFX Scene Graph", true), MetricIndicatorInline("60 fps", "In-place reconciliation", {direction: "up", value: 60})),
                  OverviewCardItem("c3", IconText(Icon("sparkles", "dev"), "info", "m", "Streaming First", "Focus & caret safe", true), MetricIndicatorInline("Native", "Light + Dark CSS", {direction: "up", value: 100}))
                ], "grid")

                tabs = Tabs([
                  TabItem("layout", "Layout & Content", [
                    Callout("info", "Interactive Gallery", "Choose a category in the toolbar above to inspect every individual component group in detail."),
                    Steps([
                      StepsItem("Streaming Parser", "Incremental AST updates via com.openui:openui-lang"),
                      StepsItem("Keyed Reconciler", "In-place JavaFX node patching with zero focus loss"),
                      StepsItem("82 Native Controls", "Styled with openui-fx-components.css in Light & Dark mode")
                    ])
                  ]),
                  TabItem("charts", "Charts Preview", [
                    Stack([
                      Card([InlineHeader("Pie / Donut"), PieChart(["Layout", "Content", "Charts", "Forms", "Cards"], [10, 11, 13, 19, 17], "donut")], "card"),
                      Card([InlineHeader("Radar"), RadarChart(["Coverage", "Streaming", "Polish", "DX", "Speed"], [Series("openui-javafx", [100, 96, 95, 94, 98])])], "card")
                    ], "row", "m")
                  ]),
                  TabItem("forms", "Forms Preview", [
                    Card([
                      Form("galleryQuick", Buttons([Button("Test Submit", @ToAssistant("Gallery quick form submitted"), "primary")], "row"), [
                        FormControl("Sample Input", Input("demo", "Type while streaming...", "text")),
                        FormControl("Quick Chips", Chips("tags", "multiple", [ChipItem("fx", "JavaFX", Icon("sparkles")), ChipItem("native", "Native", Icon("zap"))], null, ["fx"]))
                      ])
                    ], "card")
                  ])
                ])
                """;
    }

    private static String layoutGallery() {
        return """
                $openGalleryModal = false

                root = Stack([hdr, rowDemo, tabsDemo, accDemo, stepsDemo, carouselDemo, modalTrigger, galleryModal], "column", "l")

                hdr = Card([CardHeader("Layout Components (10)", "Stack · Tabs · TabItem · Accordion · AccordionItem · Steps · StepsItem · Carousel · Separator · Modal")], "card")

                rowDemo = Card([
                  InlineHeader("Stack (direction='row', wrap=true) + Separator"),
                  Stack([Tag("Stack", null, "md", "info"), Separator("vertical"), Tag("Tabs", null, "md", "success"), Separator("vertical"), Tag("Modal", null, "md", "warning")], "row", "m", "center", "start", true)
                ], "card")

                tabsDemo = Card([
                  InlineHeader("Tabs + TabItem"),
                  Tabs([
                    TabItem("t1", "First Tab", [TextContent("Tab 1 content rendered via ctx.render()", "default")]),
                    TabItem("t2", "Second Tab", [TextContent("Tab 2 preserves state smoothly during streaming.", "default")])
                  ])
                ], "card")

                accDemo = Card([
                  InlineHeader("Accordion + AccordionItem"),
                  Accordion([
                    AccordionItem("a1", "How does streaming auto-open work?", [TextContent("New sections open automatically as they arrive until the user interacts.", "default")]),
                    AccordionItem("a2", "Does it preserve expanded state?", [TextContent("Yes — keyed node reuse keeps AccordionState alive across reparses.", "default")])
                  ])
                ], "card")

                stepsDemo = Card([
                  InlineHeader("Steps + StepsItem"),
                  Steps([
                    StepsItem("Parse", "Token chunks feed `StreamParser.push(delta)`."),
                    StepsItem("Reconcile", "Nodes update in-place via `FxComponent.update`."),
                    StepsItem("Interact", "Buttons dispatch `@ToAssistant` and `@Set` actions.")
                  ])
                ], "card")

                carouselDemo = Card([
                  InlineHeader("Carousel"),
                  Carousel([
                    [Tag("Slide 1", null, "sm", "info"), TextContent("Horizontal scrollable card track", "default")],
                    [Tag("Slide 2", null, "sm", "success"), TextContent("With native prev/next controls", "default")],
                    [Tag("Slide 3", null, "sm", "warning"), TextContent("Supports card & sunk variants", "default")]
                  ], "card")
                ], "card")

                modalTrigger = Card([
                  InlineHeader("Modal (reactive $open binding)"),
                  Buttons([Button("Open Modal Dialog", Action([@Set($openGalleryModal, true)]), "primary")], "row")
                ], "card")

                galleryModal = Modal("Native JavaFX Modal", $openGalleryModal, [
                  TextContent("Press Escape or click Close to write `$openGalleryModal = false`.", "default"),
                  Buttons([Button("Close Modal", Action([@Set($openGalleryModal, false)]), "secondary")], "row")
                ], "sm")
                """;
    }

    private static String contentGallery() {
        return """
                root = Stack([hdr, cardVariants, typography, markdownCard, callouts, codeCard, mediaCard], "column", "l")

                hdr = Card([CardHeader("Content Components (11)", "Card · CardHeader · TextContent · MarkDownRenderer · Callout · TextCallout · Image · ImageBlock · ImageGallery · CodeBlock · InlineHeader")], "card")

                cardVariants = Stack([
                  Card([InlineHeader("variant='card'", "Elevated surface with subtle drop shadow")], "card"),
                  Card([InlineHeader("variant='sunk'", "Recessed tinted container")], "sunk"),
                  Card([InlineHeader("variant='clear'", "Borderless transparent container")], "clear")
                ], "row", "m")

                typography = Card([
                  InlineHeader("TextContent Sizes", "small · default · large · small-heavy · large-heavy"),
                  TextContent("small — muted helper text", "small"),
                  TextContent("default — standard body copy", "default"),
                  TextContent("large — emphasized statement", "large"),
                  TextContent("small-heavy — compact bold label", "small-heavy"),
                  TextContent("large-heavy — $148,920", "large-heavy")
                ], "card")

                markdownCard = Card([
                  InlineHeader("MarkDownRenderer (Pure JavaFX TextFlow — No WebView)"),
                  MarkDownRenderer("## Native Markdown\\nSupports **bold**, *italic*, ~~strikethrough~~, `inline code`, and [1] citations.\\n- Bullet point one\\n- Bullet point two\\n> Styled blockquote with accent bar", "sunk")
                ], "card")

                callouts = Card([
                  InlineHeader("Callout & TextCallout"),
                  Callout("info", "Info Callout", "Supports markdown **formatting** and semantic Lucide icons."),
                  Callout("success", "Success Callout", "Optional reactive `$visible` binding auto-dismisses after 3s."),
                  TextCallout("warning", "TextCallout", "Compact left-accent callout for inline annotations.")
                ], "card")

                codeCard = Card([
                  InlineHeader("CodeBlock (with Copy button)"),
                  CodeBlock("java", "ComponentRegistry reg = StandardComponents.createRegistry();\\nSystem.out.println(\"Registered: \" + reg.all().size());")
                ], "card")

                mediaCard = Card([
                  InlineHeader("Image · ImageBlock · ImageGallery"),
                  Stack([Image("Async image placeholder", ""), ImageBlock("", "ImageBlock with caption")], "row", "m"),
                  ImageGallery([
                    {src: "", alt: "Gallery Item 1", details: "Graceful fallback when offline"},
                    {src: "", alt: "Gallery Item 2", details: "Async background loading when URL is reachable"}
                  ])
                ], "card")
                """;
    }

    private static String tablesGallery() {
        return """
                root = Stack([hdr, tableCard, editCard], "column", "l")

                hdr = Card([CardHeader("Table Components (3)", "Table · Col · EditableTable")], "card")

                tableCard = Card([
                  InlineHeader("Table + Col (Column-oriented with Tag cells & pagination)"),
                  Table([
                    Col("Component", ["Table", "Col", "EditableTable"], "string"),
                    Col("Props", [1, 3, 3], "number"),
                    Col("Status", [
                      Tag("Ready", Icon("circle-check"), "sm", "success"),
                      Tag("Ready", Icon("circle-check"), "sm", "success"),
                      Tag("Inline Edit", Icon("edit"), "sm", "info")
                    ], "action")
                  ])
                ], "card")

                editCard = Card([
                  InlineHeader("EditableTable (text, number, date-single, select, url)"),
                  EditableTable("galleryEdit", [
                    {type: "text", key: "env", header: "Environment"},
                    {type: "select", key: "tier", header: "Tier", options: [{value: "prod", label: "Production"}, {value: "stage", label: "Staging"}]},
                    {type: "number", key: "replicas", header: "Replicas"},
                    {type: "date-single", key: "updated", header: "Updated"}
                  ], [
                    {id: "1", values: ["us-east-1", "prod", 12, "2026-12-12"]},
                    {id: "2", values: ["eu-west-1", "stage", 4, "2026-12-10"]}
                  ])
                ], "card")
                """;
    }

    private static String chartsGallery() {
        return """
                root = Stack([hdr, row1, row2, row3, row4], "column", "l")

                hdr = Card([CardHeader("All 13 Chart Components", "BarChart · LineChart · AreaChart · HorizontalBarChart · RadarChart · Series · PieChart · RadialChart · SingleStackedBarChart · Slice · ScatterChart · ScatterSeries · Point")], "card")

                row1 = Stack([
                  Card([InlineHeader("BarChart (grouped)"), BarChart(["Q1", "Q2", "Q3", "Q4"], [Series("2025", [40, 55, 62, 78]), Series("2026", [52, 70, 84, 98])], "grouped", "Quarter", "Score", 230)], "card"),
                  Card([InlineHeader("LineChart"), LineChart(["Mon", "Tue", "Wed", "Thu", "Fri"], [Series("Active", [120, 148, 139, 175, 210])], "natural", "Day", "Users", 230)], "card")
                ], "row", "m")

                row2 = Stack([
                  Card([InlineHeader("AreaChart"), AreaChart(["Jan", "Feb", "Mar", "Apr"], [Series("Volume", [30, 52, 48, 86])], "linear", "Month", "GB", 230)], "card"),
                  Card([InlineHeader("HorizontalBarChart"), HorizontalBarChart(["Java", "Kotlin", "Swift", "Rust"], [Series("Score", [94, 88, 82, 79])], "grouped", "Index")], "card")
                ], "row", "m")

                row3 = Stack([
                  Card([InlineHeader("PieChart (donut)"), PieChart(["Desktop", "Mobile", "CLI"], [58, 28, 14], "donut", "circular")], "card"),
                  Card([InlineHeader("RadarChart"), RadarChart(["Speed", "Memory", "UX", "Spec", "DX"], [Series("JavaFX", [95, 92, 94, 100, 96])])], "card"),
                  Card([InlineHeader("RadialChart"), RadialChart(["CPU", "RAM", "IO"], [72, 85, 54])], "card")
                ], "row", "m")

                row4 = Stack([
                  Card([InlineHeader("SingleStackedBarChart"), SingleStackedBarChart(["Passed", "Skipped", "Failed"], [92, 6, 2])], "card"),
                  Card([InlineHeader("ScatterChart + ScatterSeries + Point"), ScatterChart([ScatterSeries("Nodes", [Point(10, 20), Point(25, 44), Point(40, 62), Point(60, 88)])], "X", "Y")], "card")
                ], "column", "m")
                """;
    }

    private static String formsGallery() {
        return """
                root = Stack([hdr, formCard], "column", "l")

                hdr = Card([CardHeader("All 19 Form Components", "Form · FormControl · Label · Input · TextArea · Select · SelectItem · DatePicker · Slider · CheckBoxGroup/Item · RadioGroup/Item · SwitchGroup/Item · Chips/Item · OptionCards/Card")], "card")

                formCard = Card([
                  Label("Standalone Label Component"),
                  Form("galleryForm", Buttons([Button("Validate & Submit", @ToAssistant("Submitted form gallery"), "primary")], "row"), [
                    FormControl("Input (required)", Input("username", "Enter handle", "text", {required: true}), "Try clicking submit while empty to see FormScope validation"),
                    FormControl("TextArea", TextArea("bio", "Tell us about your JavaFX app...", 2)),
                    FormControl("Select + SelectItem", Select("framework", [SelectItem("fx", "JavaFX 21"), SelectItem("swing", "Swing"), SelectItem("compose", "Compose Desktop")], "Pick UI toolkit")),
                    FormControl("DatePicker", DatePicker("launchDate", "single")),
                    FormControl("Slider", Slider("threads", "discrete", 1, 16, 1, [8], "Worker Threads")),
                    FormControl("CheckBoxGroup + CheckBoxItem", CheckBoxGroup("checks", [CheckBoxItem("Enable Dark Mode", "Sync with OS appearance", "dark", true), CheckBoxItem("Telemetry", "Anonymous crash reports", "tel", false)])),
                    FormControl("RadioGroup + RadioItem", RadioGroup("tier", [RadioItem("Open Source", "MIT Licensed", "oss"), RadioItem("Enterprise", "SLA + Support", "ent")], "oss")),
                    FormControl("SwitchGroup + SwitchItem", SwitchGroup("switches", [SwitchItem("Auto-Reconcile", "Patch nodes in place during streaming", "rec", true)], "sunk")),
                    FormControl("Chips + ChipItem", Chips("chips", "multiple", [ChipItem("mac", "macOS"), ChipItem("win", "Windows"), ChipItem("lin", "Linux")], null, ["mac"])),
                    FormControl("OptionCards + OptionCard", OptionCards("cards", "single", [OptionCard("fast", "Fast Mode", "Low latency", Icon("zap")), OptionCard("pro", "Quality Mode", "High accuracy", Icon("sparkles"))], null, "fast"))
                  ])
                ], "card")
                """;
    }

    private static String buttonsDisplayGallery() {
        return """
                root = Stack([hdr, btnsCard, tagsCard, listsCard], "column", "l")

                hdr = Card([CardHeader("Buttons (3) & Data Display (6)", "Button · Buttons · IconButton · Icon · Tag · TagBlock · EntityList · ListBlock · ListItem")], "card")

                btnsCard = Card([
                  InlineHeader("Button Variants, Sizes & IconButton"),
                  Buttons([
                    Button("Primary", @ToAssistant("Clicked Primary"), "primary", "normal", "medium"),
                    Button("Secondary", @ToAssistant("Clicked Secondary"), "secondary", "normal", "medium"),
                    Button("Tertiary", @ToAssistant("Clicked Tertiary"), "tertiary", "normal", "medium"),
                    Button("Destructive", @ToAssistant("Clicked Destructive"), "primary", "destructive", "medium"),
                    IconButton("Refresh", Icon("refresh-cw"), @ToAssistant("Clicked IconButton"), "secondary", "medium", "circle")
                  ], "row")
                ], "card")

                tagsCard = Card([
                  InlineHeader("Icon, Tag & TagBlock"),
                  Stack([
                    Tag("Neutral", Icon("tag"), "md", "neutral"),
                    Tag("Info", Icon("info"), "md", "info"),
                    Tag("Success", Icon("circle-check"), "md", "success"),
                    Tag("Warning", Icon("alert-triangle"), "md", "warning"),
                    Tag("Danger", Icon("alert-circle"), "md", "danger")
                  ], "row", "s", "center", "start", true),
                  TagBlock(["Java 17", "JavaFX 21", "OpenUI Lang 1.3", "Zero WebView"], "sm")
                ], "card")

                listsCard = Stack([
                  Card([
                    InlineHeader("EntityList"),
                    EntityList([
                      {left: "Renderer", right: "openui-javafx"},
                      {left: "Components", right: "82 / 82", rightVariant: "number"}
                    ], "default", {left: "Property", right: "Value"}, {left: "Status", right: "Production Ready"})
                  ], "card"),
                  Card([
                    InlineHeader("ListBlock + ListItem"),
                    ListBlock([
                      ListItem("Interactive ListItem", "With actionLabel and chevron", null, "Trigger", @ToAssistant("Clicked ListItem 1")),
                      ListItem("Plain ListItem", "Without action — non-clickable")
                    ], "number", "default")
                  ], "card")
                ], "row", "m")
                """;
    }

    private static String cardsGallery() {
        return """
                root = Stack([hdr, primitivesCard, snippetBlk, overviewBlk, contextBlk, compositeBlk, visualBlk], "column", "l")

                hdr = Card([CardHeader("Cards & Primitives (17)", "Text · BoldText · IconText · ImageText · ImageTextLarge · MetricIndicatorInline · MetricIndicatorWithStrikethrough · Snippet/Overview/Context/Composite/Visual CardBlocks & Items")], "card")

                primitivesCard = Card([
                  InlineHeader("Inline Card Building Blocks (7)"),
                  Stack([
                    Text("text", "Text Primitive", "Muted subtext", "text", "md"),
                    BoldText("number", "$9,420", "+18% MoM", "metric", "md"),
                    IconText(Icon("rocket"), "soft", "m", "IconText", "With Lucide badge", true),
                    ImageText("", "Thumb", "ImageText", "Compact media + text", true, "horizontal", 36),
                    MetricIndicatorInline("99.9%", "Uptime", {direction: "up", value: 0.2}),
                    MetricIndicatorWithStrikethrough("$49", "Launch price", "$79", {direction: "down", value: 38})
                  ], "row", "l", "center", "start", true),
                  ImageTextLarge("", "Hero", "ImageTextLarge", "Large media card header", true)
                ], "card")

                snippetBlk = SnippetCardBlock([
                  SnippetCardItem("s1", IconText(Icon("cpu"), "info", "m", "Architecture", "Apple Silicon", true), BoldText("text", "arm64", "Native", "text", "sm")),
                  SnippetCardItem("s2", IconText(Icon("layers"), "success", "m", "JVM Runtime", "Java 17 LTS", true), Text("number", "21.0.6", "JavaFX", "text", "sm"))
                ], "grid")

                overviewBlk = OverviewCardBlock([
                  OverviewCardItem("o1", IconText(Icon("users"), "soft", "m", "Active Devs", "Weekly", true), MetricIndicatorInline("12,480", "+1,240 this week", {direction: "up", value: 11})),
                  OverviewCardItem("o2", IconText(Icon("star"), "warning", "m", "GitHub Stars", "Open Source", true), MetricIndicatorInline("4,920", "Trending #1", {direction: "up", value: 24}))
                ], "grid")

                contextBlk = ContextCardBlock([
                  ContextCardItem("c1", "ContextCardItem", "Supports **markdown** body and optional gray tint.", "gray"),
                  ContextCardItem("c2", Tag("Tagged Title", Icon("sparkles"), "sm", "info"), "Title slot accepts either a plain string or a `Tag` component.")
                ], "grid")

                compositeBlk = CompositeCardBlock([
                  CompositeCardItem("cp1", IconText(Icon("package"), "soft", "m", "Starter Plan", "For indie builders", true), [TagBlock(["MIT", "Unlimited"], "sm")], {price: BoldText("number", "$0", "/month", "text", "lg"), button: Button("Start Free", @ToAssistant("Selected Starter Plan"), "primary", "normal", "small")}),
                  CompositeCardItem("cp2", IconText(Icon("shield"), "info", "m", "Pro Plan", "For teams", true), [TagBlock(["SSO", "Audit"], "sm")], {price: MetricIndicatorWithStrikethrough("$29", "per seat", "$39"), button: Button("Upgrade", @ToAssistant("Selected Pro Plan"), "secondary", "normal", "small")})
                ], "grid")

                visualBlk = VisualCardBlock([
                  VisualCardItem(BoldText("text", "VisualCardItem A", "Photo-first tile with Tag overlay", "text", "md"), "v1", "", Tag("Featured", null, "sm", "info")),
                  VisualCardItem(BoldText("text", "VisualCardItem B", "Responsive grid or carousel", "text", "md"), "v2", "", Tag("New", null, "sm", "success"))
                ], "grid")
                """;
    }
}
