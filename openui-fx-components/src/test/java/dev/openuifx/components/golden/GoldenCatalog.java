package dev.openuifx.components.golden;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Curated OpenUI Lang fixtures for golden layout snapshots covering all 82 standard components,
 * their key prop variants, and representative mid-stream states.
 */
final class GoldenCatalog {

    /** Inline opaque 2x2 PNG decoded synchronously with deterministic dimensions across OSes. */
    static final String INLINE_PNG = "data:image/png;base64,"
            + "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAEUlEQVR4nGMwSJjwH4QZYAwARzQIfaOzYgMAAAAASUVORK5CYII=";

    /** One named prop variant of a component. */
    record Variant(String name, String source) {}

    /** One mid-stream scenario pushed incrementally without calling {@code finish()}. */
    record StreamScenario(String name, List<String> chunks, boolean holdPendingSlots) {}

    private GoldenCatalog() {}

    /** All 82 standard components mapped to their prop variants. */
    static Map<String, List<Variant>> components() {
        Map<String, List<Variant>> m = new LinkedHashMap<>();

        // ── Layout (10) ──────────────────────────────────────────────────────
        put(m, "Stack",
                v("column-gap-m", """
                        root = Stack([TextContent("Top"), TextContent("Bottom")], "column", "m", "stretch")
                        """),
                v("row-center-between", """
                        root = Stack([TextContent("Left"), TextContent("Right")], "row", "l", "center", "between")
                        """),
                v("row-wrap", """
                        root = Stack([Tag("One"), Tag("Two"), Tag("Three")], "row", "s", "center", "start", true)
                        """));

        put(m, "Tabs",
                v("two-tabs", """
                        root = Stack([Tabs([a, b])])
                        a = TabItem("out", "Outbound", [TextContent("08:45 Kyoto to Osaka")])
                        b = TabItem("ret", "Return", [TextContent("17:10 Osaka to Kyoto")])
                        """),
                v("three-tabs", """
                        root = Stack([Tabs([a, b, c])])
                        a = TabItem("sum", "Summary", [TextContent("All systems nominal")])
                        b = TabItem("log", "Log", [TextContent("No warnings")])
                        c = TabItem("cfg", "Config", [TextContent("Region: us-east")])
                        """));

        put(m, "TabItem",
                v("rich-content", """
                        root = Stack([Tabs([item])])
                        item = TabItem("spec", "Specifications", [
                          InlineHeader("Sensor", "Barometric"),
                          Tag("Calibrated", Icon("check"), "sm", "success")
                        ])
                        """));

        put(m, "Accordion",
                v("two-sections", """
                        root = Stack([Accordion([
                          AccordionItem("a", "Bicycles", [TextContent("Fold bikes before boarding.")]),
                          AccordionItem("b", "Luggage", [TextContent("Use the overhead racks.")])
                        ])])
                        """),
                v("single-section", """
                        root = Stack([Accordion([
                          AccordionItem("only", "Policy", [TextContent("Bring photo ID.")])
                        ])])
                        """));

        put(m, "AccordionItem",
                v("nested-body", """
                        root = Stack([Accordion([
                          AccordionItem("detail", "Safety checklist", [
                            TextContent("Inspect seals before launch."),
                            Tag("Required", null, "sm", "warning")
                          ])
                        ])])
                        """));

        put(m, "Steps",
                v("three-steps", """
                        root = Stack([Steps([
                          StepsItem("08:00", "Check in at reception."),
                          StepsItem("08:30", "Meet in the workshop."),
                          StepsItem("09:00", "Begin field survey.")
                        ])])
                        """));

        put(m, "StepsItem",
                v("title-and-details", """
                        root = Stack([Steps([
                          StepsItem("Install", "Run the setup task."),
                          StepsItem("Verify", "")
                        ])])
                        """));

        put(m, "Carousel",
                v("variant-card", """
                        root = Stack([Carousel([
                          [TextContent("01 North platform")],
                          [TextContent("02 River crossing")]
                        ], "card")])
                        """),
                v("variant-sunk", """
                        root = Stack([Carousel([
                          [TextContent("Slide A")],
                          [TextContent("Slide B")]
                        ], "sunk")])
                        """));

        put(m, "Separator",
                v("horizontal", """
                        root = Stack([TextContent("Above"), Separator("horizontal", true), TextContent("Below")])
                        """),
                v("vertical", """
                        root = Stack([TextContent("Left"), Separator("vertical", true), TextContent("Right")], "row", "m", "center")
                        """));

        put(m, "Modal",
                v("closed", """
                        $open = false
                        root = Stack([
                          Button("Open", Action([@Set($open, true)])),
                          Modal("Manifest", $open, [TextContent("Four crates")], "md")
                        ])
                        """),
                v("open-sm", """
                        $open = true
                        root = Stack([Modal("Confirm", $open, [TextContent("Archive sheet?")], "sm")])
                        """),
                v("open-lg", """
                        $open = true
                        root = Stack([Modal("Manifest", $open, [TextContent("Four crates, 86 kg")], "lg")])
                        """));

        // ── Content (11) ─────────────────────────────────────────────────────
        put(m, "Card",
                v("variant-card", """
                        root = Stack([Card([CardHeader("Field survey", "Sheet 3"), TextContent("Revised 7 April.")], "card")])
                        """),
                v("variant-sunk", """
                        root = Stack([Card([TextContent("Recessed surface")], "sunk")])
                        """),
                v("variant-clear-row", """
                        root = Stack([Card([TextContent("Alpha"), TextContent("Beta")], "clear", "row", "l", "center", "between")])
                        """));

        put(m, "CardHeader",
                v("title-and-subtitle", """
                        root = Stack([Card([CardHeader("Dashboard", "Live metrics")])])
                        """),
                v("title-only", """
                        root = Stack([Card([CardHeader("Summary")])])
                        """));

        put(m, "TextContent",
                v("sizes", """
                        root = Stack([
                          TextContent("Small note", "small"),
                          TextContent("Default body with **bold**", "default"),
                          TextContent("Large heading", "large"),
                          TextContent("Small heavy", "small-heavy"),
                          TextContent("Large heavy", "large-heavy")
                        ])
                        """));

        put(m, "MarkDownRenderer",
                v("variant-clear", """
                        root = Stack([MarkDownRenderer("## Equipment\\n- **2** levels\\n- `tripod`\\n> Keep upright.", "clear")])
                        """),
                v("variant-card", """
                        root = Stack([MarkDownRenderer("### Status\\nAll sensors **online**.", "card")])
                        """),
                v("variant-sunk", """
                        root = Stack([MarkDownRenderer("Note: times in `UTC`.", "sunk")])
                        """));

        put(m, "Callout",
                v("variant-info", """
                        root = Stack([Callout("info", "Schedule", "Readings occur hourly.")])
                        """),
                v("variant-warning", """
                        root = Stack([Callout("warning", "Frost expected", "Cover outdoor probes.")])
                        """),
                v("variant-error", """
                        root = Stack([Callout("error", "Link lost", "Retry connection.")])
                        """),
                v("variant-success", """
                        root = Stack([Callout("success", "Saved", "Changes synced.")])
                        """),
                v("variant-neutral-hidden", """
                        $show = false
                        root = Stack([
                          Callout("neutral", "Archived", "Read only."),
                          Callout("info", "Dismissed", "Should stay hidden.", $show)
                        ])
                        """));

        put(m, "TextCallout",
                v("variants", """
                        root = Stack([
                          TextCallout("neutral", "Neutral", "Baseline note."),
                          TextCallout("info", "Info", "Readings use UTC."),
                          TextCallout("warning", "Warning", "High wind."),
                          TextCallout("success", "Success", "Verified."),
                          TextCallout("danger", "Danger", "Voltage spike.")
                        ])
                        """));

        put(m, "Image",
                v("inline-png", "root = Stack([Image(\"Contour map\", \"" + INLINE_PNG + "\")])\n"),
                v("missing-src-placeholder", """
                        root = Stack([Image("Offline diagram", "")])
                        """));

        put(m, "ImageBlock",
                v("inline-png", "root = Stack([ImageBlock(\"" + INLINE_PNG + "\", \"West ridge\")])\n"),
                v("missing-src-placeholder", """
                        root = Stack([ImageBlock("", "Unavailable banner")])
                        """));

        put(m, "ImageGallery",
                v("two-images",
                        "root = Stack([ImageGallery(["
                                + "{src: \"" + INLINE_PNG + "\", alt: \"Ridge\", details: \"10 m intervals\"}, "
                                + "{src: \"" + INLINE_PNG + "\", alt: \"Summit\", details: \"5 m intervals\"}"
                                + "])])\n"));

        put(m, "CodeBlock",
                v("java", """
                        root = Stack([CodeBlock("java", "view.push(delta);\\nview.finish();")])
                        """),
                v("json", """
                        root = Stack([CodeBlock("json", "{\\"ok\\": true, \\"count\\": 3}")])
                        """));

        put(m, "InlineHeader",
                v("with-description", """
                        root = Stack([InlineHeader("Elevation", "Metres above sea level")])
                        """),
                v("heading-only", """
                        root = Stack([InlineHeader("Stations")])
                        """));

        // ── Tables (3) ───────────────────────────────────────────────────────
        put(m, "Table",
                v("typed-columns", """
                        root = Stack([Table([
                          Col("Station", ["North", "Ridge", "Lake"], "string"),
                          Col("Elevation", [420, 780, 310], "number"),
                          Col("Status", [Tag("OK", null, "sm", "success"), Tag("Wind", null, "sm", "warning"), Tag("OK", null, "sm", "success")], "action")
                        ])])
                        """),
                v("empty-rows", """
                        root = Stack([Table([
                          Col("Station", [], "string"),
                          Col("Elevation", [], "number")
                        ])])
                        """));

        put(m, "Col",
                v("string-number-action", """
                        root = Stack([Table([
                          Col("Service", ["api", "web"], "string"),
                          Col("RPS", [1240, 890], "number"),
                          Col("Action", [Button("Ping", @ToAssistant("Ping"), "secondary", "normal", "small"), Button("Ping", @ToAssistant("Ping"), "secondary", "normal", "small")], "action")
                        ])])
                        """));

        put(m, "EditableTable",
                v("text-number-select", """
                        root = Stack([EditableTable("roster", [
                          {type: "text", key: "site", header: "Station"},
                          {type: "number", key: "crew", header: "Crew"},
                          {type: "select", key: "role", header: "Role", options: [{value: "lead", label: "Lead"}, {value: "tech", label: "Tech"}]}
                        ], [
                          {id: "1", values: ["Summit", 3, "lead"]},
                          {id: "2", values: ["Base", 6, "tech"]}
                        ])])
                        """));

        // ── Charts 2D (6) ────────────────────────────────────────────────────
        put(m, "BarChart",
                v("grouped", """
                        root = Stack([BarChart(["Mon", "Tue", "Wed"], [a, b], "grouped", "Day", "Rain (mm)", 220)])
                        a = Series("North", [7, 14, 9])
                        b = Series("South", [5, 11, 8])
                        """),
                v("stacked", """
                        root = Stack([BarChart(["Q1", "Q2", "Q3"], [a, b], "stacked", "Quarter", "Units", 220)])
                        a = Series("Direct", [12, 18, 15])
                        b = Series("Partner", [8, 10, 14])
                        """));

        put(m, "LineChart",
                v("linear", """
                        root = Stack([LineChart(["06", "10", "14", "18"], [Series("Ridge", [5, 11, 14, 8])], "linear", "Hour", "C", 220)])
                        """),
                v("natural", """
                        root = Stack([LineChart(["06", "10", "14", "18"], [Series("Lake", [9, 13, 18, 11])], "natural", "Hour", "C", 220)])
                        """),
                v("step", """
                        root = Stack([LineChart(["06", "10", "14", "18"], [Series("Valve", [2, 6, 6, 3])], "step", "Hour", "Level", 220)])
                        """));

        put(m, "AreaChart",
                v("linear", """
                        root = Stack([AreaChart(["06", "10", "14", "18"], [Series("Flow", [2, 5, 11, 6])], "linear", "Hour", "m3/s", 220)])
                        """),
                v("natural", """
                        root = Stack([AreaChart(["06", "10", "14", "18"], [Series("Flow", [2, 5, 11, 6])], "natural", "Hour", "m3/s", 220)])
                        """),
                v("step", """
                        root = Stack([AreaChart(["06", "10", "14", "18"], [Series("Flow", [2, 5, 11, 6])], "step", "Hour", "m3/s", 220)])
                        """));

        put(m, "RadarChart",
                v("two-series", """
                        root = Stack([RadarChart(["Speed", "Range", "Grip", "Comfort", "Storage"], [
                          Series("Trail", [6, 9, 10, 7, 8]),
                          Series("Road", [10, 7, 6, 8, 5])
                        ])])
                        """));

        put(m, "HorizontalBarChart",
                v("grouped", """
                        root = Stack([HorizontalBarChart(["Lake", "Ridge", "Forest"], [Series("Distance", [11, 8, 4])], "grouped", "km", "Site")])
                        """),
                v("stacked", """
                        root = Stack([HorizontalBarChart(["North", "South"], [Series("Rail", [20, 14]), Series("Road", [10, 18])], "stacked", "km")])
                        """));

        put(m, "Series",
                v("with-null-gap", """
                        root = Stack([LineChart(["A", "B", "C", "D"], [Series("Signal", [10, null, 24, 18])], "linear", "", "", 200)])
                        """));

        // ── Charts 1D (4) ────────────────────────────────────────────────────
        put(m, "PieChart",
                v("pie-circular", """
                        root = Stack([PieChart(["Forest", "Meadow", "Water"], [52, 31, 17], "pie", "circular")])
                        """),
                v("donut-circular", """
                        root = Stack([PieChart(["Forest", "Meadow", "Water"], [52, 31, 17], "donut", "circular")])
                        """),
                v("donut-semiCircular", """
                        root = Stack([PieChart(["Forest", "Meadow", "Water"], [52, 31, 17], "donut", "semiCircular")])
                        """));

        put(m, "RadialChart",
                v("three-rings", """
                        root = Stack([RadialChart(["North", "South", "West"], [90, 62, 48])])
                        """));

        put(m, "SingleStackedBarChart",
                v("three-segments", """
                        root = Stack([SingleStackedBarChart(["Rail", "Road", "Foot"], [38, 17, 6])])
                        """));

        put(m, "Slice",
                v("data-markers", """
                        root = Stack([
                          Slice("Land", 71),
                          Slice("Water", 29),
                          TextContent("Hidden slice data markers")
                        ])
                        """));

        // ── Charts Scatter (3) ───────────────────────────────────────────────
        put(m, "ScatterChart",
                v("two-datasets", """
                        root = Stack([ScatterChart([noon, dusk], "Elevation (m)", "Temp (C)")])
                        noon = ScatterSeries("Noon", [Point(100, 19), Point(310, 15), Point(660, 10)])
                        dusk = ScatterSeries("Dusk", [Point(120, 14), Point(340, 11), Point(680, 6)])
                        """));

        put(m, "ScatterSeries",
                v("single-series", """
                        root = Stack([ScatterChart([ScatterSeries("Sample", [Point(10, 20), Point(40, 55)])], "X", "Y")])
                        """));

        put(m, "Point",
                v("2d-and-3d", """
                        root = Stack([ScatterChart([ScatterSeries("Cluster", [Point(10, 25), Point(30, 42, 8)])], "X", "Y")])
                        """));

        // ── Forms (19) ───────────────────────────────────────────────────────
        put(m, "Form",
                v("multi-field", """
                        $station = "North"
                        root = Stack([Form("report", btns, [
                          FormControl("Station", Input("station", "Station name", "text", {required: true}, $station), "Site code"),
                          FormControl("Notes", TextArea("notes", "Observations", 3))
                        ])])
                        btns = Buttons([
                          Button("Submit", @ToAssistant("Submit"), "primary"),
                          Button("Reset", @ToAssistant("Reset"), "secondary")
                        ])
                        """));

        put(m, "FormControl",
                v("with-and-without-hint", """
                        root = Stack([
                          FormControl("Email", Input("email", "you@example.com", "email"), "Used for alerts"),
                          FormControl("Code", Input("code", "A-12", "text"))
                        ])
                        """));

        put(m, "Label",
                v("standard", """
                        root = Stack([Label("Station name"), Label("Measurement unit")])
                        """));

        put(m, "Input",
                v("types-and-bound", """
                        $email = "ada@example.com"
                        root = Stack([
                          Input("plain", "Enter text", "text"),
                          Input("email", "you@example.com", "email", {required: true}, $email),
                          Input("secret", "Password", "password"),
                          Input("count", "0", "number")
                        ])
                        """));

        put(m, "TextArea",
                v("placeholder-and-bound", """
                        $notes = "Clear sky at 08:00."
                        root = Stack([
                          TextArea("empty", "Add observations...", 3),
                          TextArea("filled", "Notes", 4, null, $notes)
                        ])
                        """));

        put(m, "Select",
                v("sizes-and-selection", """
                        $chosen = "west"
                        root = Stack([
                          Select("s1", [SelectItem("a", "North bank"), SelectItem("b", "West ridge")], "Choose station", null, null, "small"),
                          Select("s2", [SelectItem("north", "North"), SelectItem("west", "West")], "Choose", null, $chosen, "medium"),
                          Select("s3", [SelectItem("x", "Alpha"), SelectItem("y", "Beta")], "Large select", null, null, "large")
                        ])
                        """));

        put(m, "SelectItem",
                v("options", """
                        root = Stack([Select("airport", [
                          SelectItem("sfo", "San Francisco"),
                          SelectItem("nrt", "Tokyo Narita")
                        ], "Choose airport")])
                        """));

        put(m, "DatePicker",
                v("single-and-range", """
                        $day = "2026-04-15"
                        root = Stack([
                          DatePicker("depart", "single", null, $day),
                          DatePicker("window", "range")
                        ])
                        """));

        put(m, "Slider",
                v("continuous-discrete-range", """
                        root = Stack([
                          Slider("gain", "continuous", 0, 100, 1, [40], "Gain"),
                          Slider("interval", "discrete", 5, 60, 5, [20], "Interval (min)"),
                          Slider("band", "discrete", 0, 100, 10, [20, 80], "Range")
                        ])
                        """));

        put(m, "CheckBoxGroup",
                v("mixed-checked", """
                        root = Stack([CheckBoxGroup("kit", [
                          CheckBoxItem("Compass", "Brass housing", "c", true),
                          CheckBoxItem("Map", "Waterproof sheet", "m", false)
                        ])])
                        """));

        put(m, "CheckBoxItem",
                v("checked-and-unchecked", """
                        root = Stack([CheckBoxGroup("flags", [
                          CheckBoxItem("Enabled", "Active option", "e", true),
                          CheckBoxItem("Optional", "", "o", false)
                        ])])
                        """));

        put(m, "RadioGroup",
                v("selected-default", """
                        root = Stack([RadioGroup("units", [
                          RadioItem("Metric", "Metres and Celsius", "m"),
                          RadioItem("Imperial", "Feet and Fahrenheit", "ft")
                        ], "m")])
                        """));

        put(m, "RadioItem",
                v("with-and-without-description", """
                        root = Stack([RadioGroup("seat", [
                          RadioItem("Window", "Exterior view", "w"),
                          RadioItem("Aisle", "", "a")
                        ], "a")])
                        """));

        put(m, "SwitchGroup",
                v("variants", """
                        root = Stack([
                          SwitchGroup("s1", [SwitchItem("GPS", "Every minute", "gps", true)], "clear"),
                          SwitchGroup("s2", [SwitchItem("Sync", "When online", "sync", false)], "card"),
                          SwitchGroup("s3", [SwitchItem("Alerts", "Push notice", "alerts", true)], "sunk")
                        ])
                        """));

        put(m, "SwitchItem",
                v("on-and-off", """
                        root = Stack([SwitchGroup("toggles", [
                          SwitchItem("Auto-save", "Keep drafts", "save", true),
                          SwitchItem("Verbose", "Debug log", "verb", false)
                        ], "card")])
                        """));

        put(m, "Chips",
                v("single-and-multiple", """
                        root = Stack([
                          Chips("mode", "single", [ChipItem("auto", "Auto"), ChipItem("manual", "Manual")], null, "auto"),
                          Chips("sky", "multiple", [ChipItem("fog", "Fog"), ChipItem("rain", "Rain"), ChipItem("snow", "Snow", null, true)], null, ["fog", "rain"])
                        ])
                        """));

        put(m, "ChipItem",
                v("icon-and-disabled", """
                        root = Stack([Chips("tags", "multiple", [
                          ChipItem("fast", "Direct", Icon("zap"), false),
                          ChipItem("locked", "Locked", Icon("lock"), true)
                        ], null, ["fast"])])
                        """));

        put(m, "OptionCards",
                v("single-and-multiple", """
                        root = Stack([
                          OptionCards("route", "single", [
                            OptionCard("east", "East pass", "8 km"),
                            OptionCard("west", "River trail", "11 km")
                          ], null, "east"),
                          OptionCards("addons", "multiple", [
                            OptionCard("gps", "GPS beacon", "Included", Icon("radio")),
                            OptionCard("sat", "Satellite", "Unavailable", Icon("wifi"), true)
                          ], null, ["gps"])
                        ])
                        """));

        put(m, "OptionCard",
                v("top-content-and-disabled", """
                        root = Stack([OptionCards("cabin", "single", [
                          OptionCard("econ", "Economy", "Standard seat", Icon("user"), false),
                          OptionCard("biz", "Business", "Sold out", Icon("star"), true)
                        ], null, "econ")])
                        """));

        // ── Buttons (3) ──────────────────────────────────────────────────────
        put(m, "Button",
                v("variants-sizes-types", """
                        root = Stack([
                          Button("Primary", @ToAssistant("P"), "primary", "normal", "medium"),
                          Button("Secondary", @ToAssistant("S"), "secondary", "normal", "small"),
                          Button("Tertiary", @ToAssistant("T"), "tertiary", "normal", "extra-small"),
                          Button("Delete", @ToAssistant("D"), "primary", "destructive", "large")
                        ], "row", "s", "center", "start", true)
                        """));

        put(m, "Buttons",
                v("row-and-column", """
                        root = Stack([
                          Buttons([Button("Save", @ToAssistant("Save"), "primary"), Button("Cancel", @ToAssistant("Cancel"), "secondary")], "row"),
                          Buttons([Button("Continue", @ToAssistant("Go"), "primary"), Button("Back", @ToAssistant("Back"), "tertiary")], "column")
                        ])
                        """));

        put(m, "IconButton",
                v("variants-and-shapes", """
                        root = Stack([
                          IconButton("Refresh", Icon("refresh-cw"), @ToAssistant("R"), "primary", "medium", "square"),
                          IconButton("Settings", Icon("settings"), @ToAssistant("S"), "secondary", "small", "circle"),
                          IconButton("Close", Icon("x"), @ToAssistant("X"), "tertiary", "large", "circle")
                        ], "row", "s", "center")
                        """));

        // ── Data Display (6) ─────────────────────────────────────────────────
        put(m, "TagBlock",
                v("sizes", """
                        root = Stack([
                          TagBlock(["Alpine", "Gravel"], "sm"),
                          TagBlock(["Survey", "2026"], "md"),
                          TagBlock(["Priority"], "lg")
                        ])
                        """));

        put(m, "Tag",
                v("variants-and-sizes", """
                        root = Stack([
                          Tag("Neutral", null, "sm", "neutral"),
                          Tag("Info", Icon("info"), "sm", "info"),
                          Tag("Success", Icon("check"), "md", "success"),
                          Tag("Warning", Icon("alert-triangle"), "md", "warning"),
                          Tag("Danger", Icon("alert-circle"), "lg", "danger")
                        ], "row", "s", "center", "start", true)
                        """));

        put(m, "Icon",
                v("standard-icons", """
                        root = Stack([Icon("rocket"), Icon("check"), Icon("alert-triangle")], "row", "m", "center")
                        """));

        put(m, "EntityList",
                v("default-with-header-footer", """
                        root = Stack([EntityList([
                          {left: "Ascent", right: "720 m", rightVariant: "number"},
                          {left: "Surface", right: "Gravel", rightVariant: "text"}
                        ], "default", {left: "Metric", right: "Value"}, {left: "Total", right: "1,330 m", rightVariant: "number"})])
                        """),
                v("small-rows-only", """
                        root = Stack([EntityList([
                          {left: "Min", right: "4 C", rightVariant: "number"},
                          {left: "Max", right: "18 C", rightVariant: "number"}
                        ], "small")])
                        """));

        put(m, "ListBlock",
                v("number-variant", """
                        root = Stack([ListBlock([
                          ListItem("Trailhead", "08:30"),
                          ListItem("Summit", "11:45")
                        ], "number", "default")])
                        """),
                v("image-small-variant",
                        "root = Stack([ListBlock(["
                                + "ListItem(\"Ridge\", \"East face\", {src: \"" + INLINE_PNG + "\", alt: \"Ridge\"}, \"View\", @ToAssistant(\"View\"))"
                                + "], \"image\", \"small\")])\n"));

        put(m, "ListItem",
                v("subtitle-and-action", """
                        root = Stack([ListBlock([
                          ListItem("Step One", "Inspect gear", null, "Open", @ToAssistant("Open")),
                          ListItem("Step Two")
                        ], "number")])
                        """));

        // ── Cards & Building Blocks (17) ─────────────────────────────────────
        put(m, "SnippetCardBlock",
                v("grid", """
                        root = Stack([SnippetCardBlock([
                          SnippetCardItem("a", IconText(Icon("map-pin"), "neutral", "m", "Distance", "Round trip"), BoldText("number", "12 km")),
                          SnippetCardItem("b", IconText(Icon("clock"), "info", "m", "Duration", "Estimated"), BoldText("number", "3h 20m"))
                        ], "grid")])
                        """));

        put(m, "SnippetCardItem",
                v("lhs-and-rhs", """
                        root = Stack([SnippetCardBlock([
                          SnippetCardItem("1", IconText(Icon("activity"), "soft", "m", "Latency", "p95"), BoldText("number", "42 ms"))
                        ], "grid")])
                        """));

        put(m, "OverviewCardBlock",
                v("grid", """
                        root = Stack([OverviewCardBlock([
                          OverviewCardItem("a", IconText(Icon("activity"), "neutral", "m", "Footfall", "Visitors"), MetricIndicatorInline("2,310", "Last week", {direction: "up", value: 5})),
                          OverviewCardItem("b", Text("text", "Uptime", "30d"), MetricIndicatorInline("99.9%", "SLA", {direction: "up", value: 1}))
                        ], "grid")])
                        """),
                v("carousel", """
                        root = Stack([OverviewCardBlock([
                          OverviewCardItem("a", Text("text", "Load"), MetricIndicatorInline("68%", "Avg")),
                          OverviewCardItem("b", Text("text", "Disk"), MetricIndicatorInline("44%", "Used"))
                        ], "carousel")])
                        """));

        put(m, "OverviewCardItem",
                v("icon-header-and-metric", """
                        root = Stack([OverviewCardBlock([
                          OverviewCardItem("ov", IconText(Icon("zap"), "success", "m", "Output", "Peak"), MetricIndicatorInline("1.4 MW", "Today", {direction: "up", value: 8}))
                        ], "grid")])
                        """));

        put(m, "ContextCardBlock",
                v("grid-and-carousel", """
                        root = Stack([
                          ContextCardBlock([
                            ContextCardItem("n", "North trail", "Expect **snow** above 900 m."),
                            ContextCardItem("s", Tag("Alert", null, "sm", "warning"), "Bridge closed.", "gray")
                          ], "grid"),
                          ContextCardBlock([
                            ContextCardItem("c1", "Note 1", "Carry water."),
                            ContextCardItem("c2", "Note 2", "Check forecast.", "gray")
                          ], "carousel")
                        ])
                        """));

        put(m, "ContextCardItem",
                v("default-and-gray-tag", """
                        root = Stack([ContextCardBlock([
                          ContextCardItem("a", "Summary", "Steady growth."),
                          ContextCardItem("b", Tag("Q4", null, "sm", "info"), "All **green**.", "gray")
                        ], "grid")])
                        """));

        put(m, "CompositeCardBlock",
                v("grid", """
                        root = Stack([CompositeCardBlock([
                          CompositeCardItem("kit", Text("text", "Map case"), [Text("text", "Waterproof", "A4")], {price: BoldText("number", "$19", "each"), button: Button("Add", @ToAssistant("Add"), "secondary", "normal", "small")})
                        ], "grid")])
                        """),
                v("carousel", """
                        root = Stack([CompositeCardBlock([
                          CompositeCardItem("c1", Text("text", "Compass"), [MetricIndicatorInline("4.8", "Rating")], {price: MetricIndicatorWithStrikethrough("$18", "Sale", "$24", {direction: "down", value: 25})})
                        ], "carousel")])
                        """));

        put(m, "CompositeCardItem",
                v("full-card", """
                        root = Stack([CompositeCardBlock([
                          CompositeCardItem("item", IconText(Icon("package"), "soft", "m", "Field kit", "Standard"), [BoldText("number", "1.2 kg", "Weight")], {price: BoldText("number", "$49"), button: Button("Select", @ToAssistant("Select"), "primary", "normal", "small")})
                        ], "grid")])
                        """));

        put(m, "VisualCardBlock",
                v("grid",
                        "root = Stack([VisualCardBlock(["
                                + "VisualCardItem(BoldText(\"text\", \"North ridge\"), \"a\", \"" + INLINE_PNG + "\", Tag(\"1:500\"), \"Contours\"), "
                                + "VisualCardItem(BoldText(\"text\", \"South pass\"), \"b\")"
                                + "], \"grid\")])\n"),
                v("carousel",
                        "root = Stack([VisualCardBlock(["
                                + "VisualCardItem(BoldText(\"text\", \"Summit\"), \"s\", \"" + INLINE_PNG + "\", Tag(\"Peak\"), \"Summit\")"
                                + "], \"carousel\")])\n"));

        put(m, "VisualCardItem",
                v("image-and-tag",
                        "root = Stack([VisualCardBlock(["
                                + "VisualCardItem(BoldText(\"text\", \"West ridge\", \"780 m\"), \"v1\", \"" + INLINE_PNG + "\", Tag(\"Active\", null, \"sm\", \"success\"), \"Ridge\")"
                                + "], \"grid\")])\n"));

        put(m, "Text",
                v("variants-and-sizes", """
                        root = Stack([
                          Text("text", "Revenue", "Monthly", "text", "sm"),
                          Text("number", "1,420", "+8%", "metric", "lg")
                        ])
                        """));

        put(m, "BoldText",
                v("variants-and-sizes", """
                        root = Stack([
                          BoldText("text", "Operations", "Active", "text", "md"),
                          BoldText("number", "$42,800", "+12%", "metric", "lg")
                        ])
                        """));

        put(m, "IconText",
                v("horizontal-and-vertical", """
                        root = Stack([
                          IconText(Icon("activity"), "soft", "m", "Latency", "p95", true, "horizontal"),
                          IconText(Icon("check"), "success", "l", "Healthy", "All nodes", false, "vertical")
                        ])
                        """));

        put(m, "ImageText",
                v("horizontal-and-vertical",
                        "root = Stack(["
                                + "ImageText(\"" + INLINE_PNG + "\", \"Contours\", \"North ridge\", \"Sheet 4\", true, \"horizontal\", 48), "
                                + "ImageText(\"" + INLINE_PNG + "\", \"Contours\", \"South ridge\", \"Sheet 5\", false, \"vertical\", 48)"
                                + "])\n"));

        put(m, "ImageTextLarge",
                v("bold-and-regular",
                        "root = Stack(["
                                + "ImageTextLarge(\"" + INLINE_PNG + "\", \"Contours\", \"North ridge\", \"Sheet 4\", true), "
                                + "ImageTextLarge(\"" + INLINE_PNG + "\", \"Contours\", \"South ridge\", \"Sheet 5\", false)"
                                + "])\n"));

        put(m, "MetricIndicatorInline",
                v("up-down-and-plain", """
                        root = Stack([
                          MetricIndicatorInline("99.98%", "30d SLA", {direction: "up", value: 4}),
                          MetricIndicatorInline("142 ms", "p95", {direction: "down", value: 12}),
                          MetricIndicatorInline("18", "Active sensors")
                        ])
                        """));

        put(m, "MetricIndicatorWithStrikethrough",
                v("down-and-up", """
                        root = Stack([
                          MetricIndicatorWithStrikethrough("$18", "Map case", "$24", {direction: "down", value: 25}),
                          MetricIndicatorWithStrikethrough("$120", "Pro tier", "$99", {direction: "up", value: 21})
                        ])
                        """));

        return m;
    }

    /** Representative mid-stream states captured while {@code streaming == true} (before {@code finish()}). */
    static List<StreamScenario> midStreamScenarios() {
        return List.of(
                new StreamScenario("form-partial", List.of(
                        """
                        root = Stack([header, form])
                        header = InlineHeader("Field report", "Streaming form")
                        form = Form("report", send, [f1, f2])
                        send = Buttons([Button("Submit", @ToAssistant("Submit"))])
                        f1 = FormControl("Station", Input("station", "Station name", "text"))
                        """,
                        "f2 = FormControl(\"Notes\", TextArea(\"notes\", \"Add notes"
                ), false),

                new StreamScenario("form-pending-slots", List.of(
                        """
                        root = Stack([header, summary, form])
                        header = InlineHeader("Field report", "Waiting for sections")
                        """
                ), true),

                new StreamScenario("table-partial", List.of(
                        """
                        root = Stack([Table([c1, c2])])
                        c1 = Col("Station", ["North", "Ridge"], "string")
                        c2 = Col("Elevation", [420, 780], "number")
                        """,
                        """
                        c1 = Col("Station", ["North", "Ridge", "Lake
                        """
                ), false),

                new StreamScenario("chart-partial", List.of(
                        """
                        root = Stack([BarChart(weeks, [north], "grouped", "Week", "Rain (mm)", 220)])
                        weeks = ["W1", "W2"]
                        north = Series("North", [7, 14])
                        """,
                        """
                        weeks = ["W1", "W2", "W3", "W4"]
                        north = Series("North", [7, 14, 9
                        """
                ), false),

                new StreamScenario("markdown-partial", List.of(
                        """
                        root = Stack([MarkDownRenderer("## Equipment\\n- **2** levels\\n- **3** tri
                        """
                ), false),

                new StreamScenario("tabs-partial", List.of(
                        """
                        root = Stack([Tabs([t1, t2])])
                        t1 = TabItem("a", "Outbound", [TextContent("08:45 Depart")])
                        t2 = TabItem("b", "Return", [])
                        """,
                        """
                        t2 = TabItem("b", "Return", [TextContent("17:10 Return"), TextContent("Platform 4")])
                        """
                ), false),

                new StreamScenario("accordion-partial", List.of(
                        """
                        root = Stack([Accordion([a1])])
                        a1 = AccordionItem("one", "First section", [TextContent("Initial body")])
                        """,
                        """
                        root = Stack([Accordion([a1, a2])])
                        a2 = AccordionItem("two", "Second section", [TextContent("Streaming body")])
                        """
                ), false)
        );
    }

    private static void put(Map<String, List<Variant>> map, String component, Variant... variants) {
        if (map.put(component, List.of(variants)) != null) {
            throw new IllegalStateException("Duplicate golden catalog entry: " + component);
        }
    }

    private static Variant v(String name, String source) {
        return new Variant(name, source);
    }
}
