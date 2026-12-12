package dev.openuifx.components;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.Themes;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Renders every component group in both Light ("paper") and Dark ("graphite") themes,
 * plus interactive/edge states (hover, focus, pressed, disabled, error, streaming-pending,
 * empty/mid-stream charts, long wrapping text) to {@code build/gallery/*.png}.
 */
class ComponentGallerySnapshotTest {

    private static final Path OUT_DIR = Path.of("build/gallery");
    private static final ActionRef SAMPLE_ACTION = () -> "ToAssistant(\"Run\")";
    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() throws IOException {
        FxTestSupport.ensureToolkit();
        ComponentFonts.ensureLoaded();
        registry = StandardComponents.createRegistry();
        Files.createDirectories(OUT_DIR);
    }

    @Test
    void bundledIbmPlexFontsLoadCleanly() {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> families = Font.getFamilies();
            boolean hasSans = families.stream().anyMatch(f -> f.startsWith("IBM Plex Sans"));
            boolean hasMono = families.stream().anyMatch(f -> f.startsWith("IBM Plex Mono"));
            System.out.println("Loaded IBM Plex families: " + families.stream()
                    .filter(f -> f.contains("Plex")).toList());
            assertTrue(hasSans, "IBM Plex Sans should be loaded via Font.loadFont");
            assertTrue(hasMono, "IBM Plex Mono should be loaded via Font.loadFont");
        });
    }

    @Test
    void focusAndHoverPreserveButtonGeometry() {
        FxTestSupport.runOnFxAndWait(() -> {
            var ctx = new FakeRenderContext(registry);
            Node button = ctx.render(ui("IconButton", "settings", "name", "settings", "variant", "secondary"));
            var root = new StackPane(button);
            root.getStyleClass().add("openui-root");
            Scene scene = new Scene(root);
            scene.getStylesheets().add(StandardComponents.stylesheetUrl());
            root.applyCss();
            double width = button.prefWidth(-1);
            double height = button.prefHeight(-1);
            for (String state : List.of("hover", "focused", "armed")) {
                button.pseudoClassStateChanged(PseudoClass.getPseudoClass(state), true);
                root.applyCss();
                assertEquals(width, button.prefWidth(-1), 0.01, state);
                assertEquals(height, button.prefHeight(-1), 0.01, state);
            }
        });
    }

    @Test
    void barFillsAreFlatInBothOrientationsAndThemes() {
        FxTestSupport.runOnFxAndWait(() -> {
            for (Themes theme : Themes.values()) {
                FakeRenderContext ctx = new FakeRenderContext(registry);
                ctx.theme = theme;
                for (String type : List.of("BarChart", "HorizontalBarChart")) {
                    Node chart = ctx.render(ui(type, type, "labels", List.of("A", "B"),
                            "series", List.of(ui("Series", "s", "category", "Count", "values", List.of(18, 9)))));
                    var root = new StackPane(chart);
                    root.getStyleClass().add("openui-root");
                    if (theme.dark()) root.getStyleClass().add("openui-dark");
                    Scene scene = new Scene(root, 640, 320);
                    scene.getStylesheets().add(StandardComponents.stylesheetUrl());
                    root.applyCss();
                    root.layout();
                    var plot = (javafx.scene.chart.XYChart<?, ?>) chart.lookup(".openui-chart");
                    var bar = (StackPane) plot.getData().get(0).getData().get(0).getNode();
                    assertNotNull(bar);
                    assertEquals(Color.web(theme.dark() ? "#ECE8DE" : "#1A1A18"),
                            bar.getBackground().getFills().get(0).getFill());
                    assertTrue(bar.getChildren().get(0).isVisible());
                }
            }
        });
    }

    @Test
    void renderAllComponentGallerySheets() {
        FxTestSupport.runOnFxAndWait(() -> {
            try {
                for (boolean dark : new boolean[]{false, true}) {
                    String mode = dark ? "dark" : "light";
                    snapshotSheet("01-layout-content-" + mode + ".png", dark, this::buildLayoutAndContent);
                    snapshotSheet("02-forms-controls-" + mode + ".png", dark, this::buildFormsAndButtons);
                    snapshotSheet("03-tables-display-cards-" + mode + ".png", dark, this::buildTablesDisplayCards);
                    snapshotSheet("04-charts-" + mode + ".png", dark, this::buildCharts);
                    snapshotSheet("05-states-edgecases-" + mode + ".png", dark, this::buildStatesAndEdgeCases);
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    @FunctionalInterface
    private interface SheetBuilder {
        Node build(FakeRenderContext ctx);
    }

    private void snapshotSheet(String filename, boolean dark, SheetBuilder builder) throws IOException {
        FakeRenderContext ctx = new FakeRenderContext(registry);
        ctx.theme = dark ? Themes.DARK : Themes.LIGHT;
        ctx.formScope = new FakeRenderContext.FakeFormScope("gallery");

        Node content = builder.build(ctx);

        VBox view = new VBox(content);
        view.setFillWidth(true);
        view.getStyleClass().addAll("openui-fx", "openui-root");
        if (dark) view.getStyleClass().addAll("dark", "openui-dark");

        StackPane root = new StackPane(view);
        String bgHex = dark ? "#141413" : "#F3F0E8";
        root.setStyle("-fx-padding: 24; -fx-background-color: " + bgHex + ";");

        Scene scene = new Scene(root, 1140, 10);
        scene.setFill(Color.web(bgHex));
        var coreCss = dev.openuifx.OpenUIView.class.getResource("openui-fx.css");
        if (coreCss != null) scene.getStylesheets().add(coreCss.toExternalForm());
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());

        root.applyCss();
        root.layout();
        double height = Math.min(3400, Math.max(400, root.prefHeight(1140)));
        root.resize(1140, height);
        root.applyCss();
        root.layout();

        Path outFile = OUT_DIR.resolve(filename);
        WritableImage image = root.snapshot(null, new WritableImage(1140, (int) Math.ceil(height)));
        ImageIO.write(toBuffered(image), "png", outFile.toFile());
        assertTrue(Files.exists(outFile) && Files.size(outFile) > 500, "Missing or empty gallery PNG: " + outFile);
    }

    // ── Sheet 1: Layout & Content ────────────────────────────────────────────

    private Node buildLayoutAndContent(FakeRenderContext ctx) {
        UINode header = ui("Card", "lc-hdr",
                "variant", "card", "direction", "column", "gap", "s",
                "children", List.of(
                        ui("CardHeader", "lc-ch", "title", "Layout & Content Specification", "subtitle", "Cards, typography scale, markdown, callouts, tabs, accordion, steps, carousel, code, images"),
                        ui("Stack", "lc-type", "direction", "column", "gap", "xs", "children", List.of(
                                ui("TextContent", "t-lh", "text", "Display Heavy — 24px Instrument Scale", "size", "large-heavy"),
                                ui("TextContent", "t-l", "text", "Section Lead — 17px Regular Sans", "size", "large"),
                                ui("TextContent", "t-d", "text", "Body default — 13.5px · Last sample received at 14:00 UTC.", "size", "default"),
                                ui("TextContent", "t-sh", "text", "SMALL HEAVY LABEL · METADATA", "size", "small-heavy"),
                                ui("TextContent", "t-s", "text", "Secondary caption — 12px · Sensor 04", "size", "small")
                        ))
                ));

        UINode callouts = ui("Card", "lc-callouts", "variant", "card", "children", List.of(
                ui("InlineHeader", "ih-cal", "heading", "Callouts & TextCallouts", "description", "Sampling log · 09:00–14:00 UTC"),
                ui("Callout", "cal-info", "variant", "info", "title", "Telemetry Calibration", "description", "Sampling interval locked to **250 ms** across 4 clusters."),
                ui("Callout", "cal-ok", "variant", "success", "title", "Verification Passed", "description", "All four clusters returned the same **checksum**."),
                ui("Callout", "cal-warn", "variant", "warning", "title", "Elevated Latency", "description", "eu-west-1 p99 reached **318 ms** (+42 ms vs baseline)."),
                ui("Callout", "cal-err", "variant", "error", "title", "Circuit Breaker Open", "description", "Upstream ledger timeout after **3 retries**."),
                ui("TextCallout", "tcal-1", "variant", "neutral", "title", "Operator note", "description", "Use `eu-west-1` as the reference for the next capture.")
        ));

        UINode tabsAndAcc = ui("Card", "lc-tabs-acc", "variant", "card", "children", List.of(
                ui("Tabs", "tabs-1", "items", List.of(
                        ui("TabItem", "ti-1", "value", "md", "trigger", "Markdown & Code", "content", List.of(
                                ui("MarkDownRenderer", "md-1", "variant", "sunk", "textMarkdown",
                                        "### Calibration Summary\nMeasured throughput reached **48,920 RPS** with `p99 = 142ms` [1].\n- East · 28,800 requests per second\n- West · 20,120 requests per second\n> Repeat this run after the cache expires."),
                                ui("CodeBlock", "cb-1", "language", "java", "codeString",
                                        "ComponentRegistry reg = StandardComponents.createRegistry();\nOpenUIView view = new OpenUIView(StandardLibrary.load(), reg);")
                        )),
                        ui("TabItem", "ti-2", "value", "steps", "trigger", "Procedure", "content", List.of(
                                ui("TextContent", "ti2-t", "text", "Secondary tab content", "size", "default")
                        ))
                )),
                ui("Separator", "sep-2", "orientation", "horizontal"),
                ui("Accordion", "acc-1", "items", List.of(
                        ui("AccordionItem", "ai-1", "value", "a1", "trigger", "SOC 2 Type II Controls", "content", List.of(
                                ui("TextContent", "at-1", "text", "Automated evidence collection runs daily across IAM and CI/CD pipelines.", "size", "default")
                        )),
                        ui("AccordionItem", "ai-2", "value", "a2", "trigger", "KMS Envelope Encryption", "content", List.of(
                                ui("TextContent", "at-2", "text", "AES-256-GCM workspace keys.", "size", "default")
                        ))
                )),
                ui("Separator", "sep-3", "orientation", "horizontal"),
                ui("Steps", "steps-1", "items", List.of(
                        ui("StepsItem", "s-1", "title", "08:30 · Initialize Rig", "details", "Verify baseline voltage and thermal sensors."),
                        ui("StepsItem", "s-2", "title", "11:00 · Capture Trace", "details", "Stream telemetry frames over native JavaFX pulse.")
                ))
        ));

        UINode media = ui("Card", "lc-media", "variant", "card", "children", List.of(
                ui("InlineHeader", "ih-med", "heading", "Carousel & Image Frames", "description", "Ruled placeholders and horizontal deck"),
                ui("Carousel", "car-1", "variant", "sunk", "children", List.of(
                        List.of(ui("Tag", "ct1", "text", "Specimen A", "variant", "warning", "size", "sm"),
                                ui("TextContent", "cx1", "text", "Check the sensor lead before repeating the measurement.", "size", "default")),
                        List.of(ui("Tag", "ct2", "text", "Specimen B", "variant", "success", "size", "sm"),
                                ui("TextContent", "cx2", "text", "Within 0.2 mm of the reference.", "size", "default")),
                        List.of(ui("Tag", "ct3", "text", "Specimen C", "variant", "info", "size", "sm"),
                                ui("TextContent", "cx3", "text", "Awaiting a second measurement.", "size", "default"))
                )),
                ui("ImageGallery", "ig-1", "images", List.of(
                        Map.of("src", "", "alt", "Schematic Fig. A", "details", "Front elevation · 1:20"),
                        Map.of("src", "", "alt", "Schematic Fig. B", "details", "Cross section · 1:20")
                ))
        ));

        return ctx.render(ui("Stack", "lc-root", "direction", "column", "gap", "l",
                "children", List.of(header, callouts, tabsAndAcc, media)));
    }

    // ── Sheet 2: Forms, Controls & Buttons ───────────────────────────────────

    private Node buildFormsAndButtons(FakeRenderContext ctx) {
        ctx.formScope.errors.put("emailErr", "Must match an authorized corporate domain");

        UINode buttonsCard = ui("Card", "fb-btns", "variant", "card", "children", List.of(
                ui("InlineHeader", "ih-btns", "heading", "Buttons & IconButtons", "description", "Solid ink primary, hairline secondary, bare tertiary, muted destructive"),
                ui("Buttons", "btns-row1", "direction", "row", "buttons", List.of(
                        ui("Button", "b-p", "label", "Execute Check", "action", SAMPLE_ACTION, "variant", "primary", "size", "medium"),
                        ui("Button", "b-s", "label", "View Runbook", "action", SAMPLE_ACTION, "variant", "secondary", "size", "medium"),
                        ui("Button", "b-t", "label", "Cancel", "action", SAMPLE_ACTION, "variant", "tertiary", "size", "medium"),
                        ui("Button", "b-dp", "label", "Revoke Keys", "action", SAMPLE_ACTION, "variant", "primary", "type", "destructive", "size", "medium"),
                        ui("Button", "b-ds", "label", "Rotate Keys", "action", SAMPLE_ACTION, "variant", "secondary", "type", "destructive", "size", "medium"),
                        ui("IconButton", "ib-1", "name", "Refresh", "icon", ui("Icon", "ic-r", "name", "refresh-cw"), "action", SAMPLE_ACTION, "variant", "secondary", "size", "medium", "shape", "square"),
                        ui("IconButton", "ib-2", "name", "Settings", "icon", ui("Icon", "ic-s", "name", "settings"), "action", SAMPLE_ACTION, "variant", "primary", "size", "medium", "shape", "square")
                )),
                ui("Buttons", "btns-sizes", "direction", "row", "buttons", List.of(
                        ui("Button", "b-xs", "label", "Extra Small", "variant", "secondary", "size", "extra-small"),
                        ui("Button", "b-sm", "label", "Small", "variant", "secondary", "size", "small"),
                        ui("Button", "b-md", "label", "Medium", "variant", "secondary", "size", "medium"),
                        ui("Button", "b-lg", "label", "Large", "variant", "primary", "size", "large")
                ))
        ));

        UINode formCard = ui("Card", "fb-form", "variant", "card", "children", List.of(
                ui("CardHeader", "ch-form", "title", "Instrument Configuration Form", "subtitle", "Custom hairline inputs, select, date picker, slider, checkboxes, radios, switches, chips, option cards"),
                ui("Form", "form-1", "name", "cfg",
                        "fields", List.of(
                                ui("FormControl", "fc-oc", "label", "Calibration Profile", "hint", "Select a profile for this capture.",
                                        "input", ui("OptionCards", "oc-1", "name", "profile", "type", "single", "defaultValue", "precision", "items", List.of(
                                                ui("OptionCard", "oc-a", "value", "standard", "title", "Standard", "subtitle", "10 Hz · 12-bit · Low power", "topContent", ui("Icon", "oci-1", "name", "activity")),
                                                ui("OptionCard", "oc-b", "value", "precision", "title", "Precision", "subtitle", "100 Hz · 24-bit · Lab grade", "topContent", ui("Icon", "oci-2", "name", "target")),
                                                ui("OptionCard", "oc-c", "value", "burst", "title", "Burst Capture", "subtitle", "1 kHz · Ring buffer · Triggered", "topContent", ui("Icon", "oci-3", "name", "zap"))
                                        ))),
                                ui("Stack", "in-row", "direction", "row", "gap", "m", "children", List.of(
                                        ui("FormControl", "fc-1", "label", "Operator Name", "hint", "Printed on log header",
                                                "input", ui("Input", "in-name", "name", "op", "placeholder", "Dr. Maya Lin", "value", "Maya Lin")),
                                        ui("FormControl", "fc-2", "label", "Alert Email (Validation Error)", "hint", "Receives threshold breaches",
                                                "input", ui("Input", "in-err", "name", "emailErr", "placeholder", "ops@lab.org", "value", "invalid@"))
                                )),
                                ui("Stack", "sel-row", "direction", "row", "gap", "m", "children", List.of(
                                        ui("FormControl", "fc-3", "label", "Target Cluster",
                                                "input", ui("Select", "sel-1", "name", "cluster", "placeholder", "Select cluster", "items", List.of(
                                                        ui("SelectItem", "si-1", "value", "us-east", "label", "us-east-1 (Primary)"),
                                                        ui("SelectItem", "si-2", "value", "eu-west", "label", "eu-west-1 (Failover)")
                                                ))),
                                        ui("FormControl", "fc-4", "label", "Maintenance Window",
                                                "input", ui("DatePicker", "dp-1", "name", "window", "mode", "range"))
                                )),
                                ui("FormControl", "fc-chips", "label", "Telemetry Channels",
                                        "input", ui("Chips", "ch-1", "name", "channels", "type", "multiple", "defaultValue", List.of("cpu", "mem"), "items", List.of(
                                                ui("ChipItem", "ci-1", "value", "cpu", "label", "CPU Load", "icon", ui("Icon", "ic-cpu", "name", "cpu")),
                                                ui("ChipItem", "ci-2", "value", "mem", "label", "Memory RSS", "icon", ui("Icon", "ic-mem", "name", "layers")),
                                                ui("ChipItem", "ci-3", "value", "net", "label", "Socket I/O", "icon", ui("Icon", "ic-net", "name", "wifi")),
                                                ui("ChipItem", "ci-4", "value", "disk", "label", "NVMe Queue", "icon", ui("Icon", "ic-dsk", "name", "database"))
                                        ))),
                                ui("Slider", "sl-1", "name", "rate", "variant", "discrete", "min", 100, "max", 5000, "step", 100, "defaultValue", List.of(1500), "label", "API Rate Limit (req / min)"),
                                ui("Stack", "toggles-row", "direction", "row", "gap", "l", "children", List.of(
                                        ui("CheckBoxGroup", "cbg-1", "name", "checks", "items", List.of(
                                                ui("CheckBoxItem", "cbi-1", "name", "a", "label", "Hardware Timestamps", "description", "PTP clock synchronization", "defaultChecked", true),
                                                ui("CheckBoxItem", "cbi-2", "name", "b", "label", "Raw Frame Dump", "description", "Archive uncompressed samples", "defaultChecked", false)
                                        )),
                                        ui("RadioGroup", "rg-1", "name", "mode", "defaultValue", "sso", "items", List.of(
                                                ui("RadioItem", "ri-1", "value", "sso", "label", "SAML 2.0 + OIDC", "description", "Federated enterprise identity"),
                                                ui("RadioItem", "ri-2", "value", "passkey", "label", "Passkeys + FIDO2", "description", "Hardware-bound authentication")
                                        ))
                                )),
                                ui("SwitchGroup", "swg-1", "name", "switches", "variant", "sunk", "items", List.of(
                                        ui("SwitchItem", "swi-1", "name", "mfa", "label", "Enforce Hardware MFA", "description", "Require FIDO2 key for all admins", "defaultChecked", true),
                                        ui("SwitchItem", "swi-2", "name", "egress", "label", "Strict Egress Allowlist", "description", "Block outbound unverified calls", "defaultChecked", false)
                                )),
                                ui("FormControl", "fc-ta", "label", "Runbook Notes",
                                        "input", ui("TextArea", "ta-1", "name", "notes", "placeholder", "Enter calibration notes or anomaly observations...", "rows", 3))
                        ),
                        "buttons", ui("Buttons", "form-btns", "direction", "row", "buttons", List.of(
                                ui("Button", "fb-save", "label", "Apply Configuration", "variant", "primary", "size", "medium"),
                                ui("Button", "fb-rst", "label", "Reset Defaults", "variant", "secondary", "size", "medium")
                        )))
        ));

        return ctx.render(ui("Stack", "fb-root", "direction", "column", "gap", "l",
                "children", List.of(buttonsCard, formCard)));
    }

    // ── Sheet 3: Tables, Display & Card Blocks ───────────────────────────────

    private Node buildTablesDisplayCards(FakeRenderContext ctx) {
        UINode overview = ui("OverviewCardBlock", "ov-blk", "layout", "grid", "items", List.of(
                ui("OverviewCardItem", "o1", "id", "o1",
                        "top", ui("IconText", "oit1", "icon", ui("Icon", "oic1", "name", "activity"), "iconVariant", "info", "iconSize", "m", "title", "Throughput", "subtitle", "Requests / sec", "bold", true),
                        "bottom", ui("MetricIndicatorInline", "om1", "value", "48,920", "subtext", "Peak 54.1k", "trend", Map.of("direction", "up", "value", 14.2))),
                ui("OverviewCardItem", "o2", "id", "o2",
                        "top", ui("IconText", "oit2", "icon", ui("Icon", "oic2", "name", "shield-check"), "iconVariant", "success", "iconSize", "m", "title", "Global SLA", "subtitle", "30-day rolling", "bold", true),
                        "bottom", ui("MetricIndicatorInline", "om2", "value", "99.98%", "subtext", "Target 99.95%", "trend", Map.of("direction", "up", "value", 0.03))),
                ui("OverviewCardItem", "o3", "id", "o3",
                        "top", ui("IconText", "oit3", "icon", ui("Icon", "oic3", "name", "clock"), "iconVariant", "warning", "iconSize", "m", "title", "API p99", "subtitle", "Edge to origin", "bold", true),
                        "bottom", ui("MetricIndicatorInline", "om3", "value", "142 ms", "subtext", "Baseline 118 ms", "trend", Map.of("direction", "down", "value", 8.4))),
                ui("OverviewCardItem", "o4", "id", "o4",
                        "top", ui("IconText", "oit4", "icon", ui("Icon", "oic4", "name", "alert-triangle"), "iconVariant", "danger", "iconSize", "m", "title", "Error Rate", "subtitle", "5xx responses", "bold", true),
                        "bottom", ui("MetricIndicatorInline", "om4", "value", "0.04%", "subtext", "19 errors / hr", "trend", Map.of("direction", "down", "value", 12.0)))
        ));

        UINode tableCard = ui("Card", "td-tbl", "variant", "card", "children", List.of(
                ui("InlineHeader", "ih-tbl", "heading", "Core Microservices", "description", "Traffic and response time · Last 60 seconds"),
                ui("Table", "tbl-1", "columns", List.of(
                        ui("Col", "c1", "label", "Service", "type", "string", "data", List.of("gateway-edge", "checkout-api", "payments-ledger", "search-index")),
                        ui("Col", "c2", "label", "Primary Region", "type", "string", "data", List.of("us-east-1", "eu-west-1", "us-east-1", "us-west-2")),
                        ui("Col", "c3", "label", "RPS", "type", "number", "data", List.of(24100, 8420, 4190, 9310)),
                        ui("Col", "c4", "label", "p95 (ms)", "type", "number", "data", List.of(18, 194, 42, 31)),
                        ui("Col", "c5", "label", "Status", "type", "action", "data", List.of(
                                ui("Tag", "st1", "text", "Healthy", "size", "sm", "variant", "success"),
                                ui("Tag", "st2", "text", "Degraded", "size", "sm", "variant", "warning"),
                                ui("Tag", "st3", "text", "Healthy", "size", "sm", "variant", "success"),
                                ui("Tag", "st4", "text", "Incident", "size", "sm", "variant", "danger")
                        ))
                )),
                ui("Separator", "sep-et", "orientation", "horizontal"),
                ui("EditableTable", "et-1", "name", "rbac",
                        "columns", List.of(
                                Map.of("type", "text", "key", "role", "header", "Role Name"),
                                Map.of("type", "select", "key", "scope", "header", "Scope", "options", List.of(
                                        Map.of("value", "read", "label", "Read"), Map.of("value", "write", "label", "Write"), Map.of("value", "admin", "label", "Admin")
                                )),
                                Map.of("type", "number", "key", "seats", "header", "Seats"),
                                Map.of("type", "date-single", "key", "review", "header", "Next Review")
                        ),
                        "data", List.of(
                                Map.of("id", "r1", "values", List.of("Platform SRE", "admin", 6, "2027-01-15")),
                                Map.of("id", "r2", "values", List.of("Product Eng", "write", 28, "2027-02-01"))
                        ))
        ));

        Map<String, Object> f1 = new LinkedHashMap<>();
        f1.put("price", ui("MetricIndicatorWithStrikethrough", "mp1", "value", "$3,499", "subtext", "Free express shipping", "previousValue", "$3,899", "trend", Map.of("direction", "down", "value", 10)));
        f1.put("button", ui("Button", "mb1", "label", "Order Now", "variant", "primary", "size", "small"));

        Map<String, Object> f2 = new LinkedHashMap<>();
        f2.put("price", ui("MetricIndicatorWithStrikethrough", "mp2", "value", "$1,399", "subtext", "In stock", "previousValue", "$1,599", "trend", Map.of("direction", "down", "value", 12.5)));
        f2.put("button", ui("Button", "mb2", "label", "Add to Setup", "variant", "primary", "size", "small"));

        Map<String, Object> f3 = new LinkedHashMap<>();
        f3.put("price", ui("MetricIndicatorWithStrikethrough", "mp3", "value", "$219", "subtext", "Limited batch", "previousValue", "$269", "trend", Map.of("direction", "down", "value", 18.5)));
        f3.put("button", ui("Button", "mb3", "label", "Select Board", "variant", "secondary", "size", "small"));

        UINode composite = ui("CompositeCardBlock", "comp-blk", "layout", "grid", "items", List.of(
                ui("CompositeCardItem", "cp1", "id", "1",
                        "header", ui("IconText", "cph1", "icon", ui("Icon", "cpi1", "name", "laptop"), "iconVariant", "neutral", "iconSize", "l", "title", "Studio Pro 16", "subtitle", "M4 Max · 64GB · 2TB NVMe", "bold", true),
                        "body", List.of(ui("TagBlock", "ctb1", "tags", List.of("In Stock", "24h Ship", "3-Yr Care"), "size", "sm")),
                        "footer", f1),
                ui("CompositeCardItem", "cp2", "id", "2",
                        "header", ui("IconText", "cph2", "icon", ui("Icon", "cpi2", "name", "monitor"), "iconVariant", "info", "iconSize", "l", "title", "Chroma 5K Display", "subtitle", "27-inch · 218 PPI · P3", "bold", true),
                        "body", List.of(ui("TagBlock", "ctb2", "tags", List.of("Nano-Texture", "Thunderbolt 4"), "size", "sm")),
                        "footer", f2),
                ui("CompositeCardItem", "cp3", "id", "3",
                        "header", ui("IconText", "cph3", "icon", ui("Icon", "cpi3", "name", "keyboard"), "iconVariant", "success", "iconSize", "l", "title", "Tactile 75% Pro", "subtitle", "CNC Aluminum · Hot-Swap", "bold", true),
                        "body", List.of(ui("TagBlock", "ctb3", "tags", List.of("Gasket Mount", "Tri-Mode"), "size", "sm")),
                        "footer", f3)
        ));

        UINode visual = ui("VisualCardBlock", "vis-blk", "layout", "grid", "items", List.of(
                ui("VisualCardItem", "v1", "id", "v1", "bgImageSrc", "", "bgImageAlt", "Minimalist Desk Rig",
                        "tag", ui("Tag", "vt1", "text", "Desk Tour", "size", "sm", "variant", "info"),
                        "body", ui("BoldText", "vb1", "variant", "text", "value", "Minimalist Desk Rig", "subtext", "Single-cable Thunderbolt dock", "size", "md")),
                ui("VisualCardItem", "v2", "id", "v2", "bgImageSrc", "", "bgImageAlt", "Acoustic Studio Kit",
                        "tag", ui("Tag", "vt2", "text", "Audio", "size", "sm", "variant", "success"),
                        "body", ui("BoldText", "vb2", "variant", "text", "value", "Acoustic Studio Kit", "subtext", "Open-back planar headphones", "size", "md")),
                ui("VisualCardItem", "v3", "id", "v3", "bgImageSrc", "", "bgImageAlt", "Travel Dev Kit",
                        "tag", ui("Tag", "vt3", "text", "Portable", "size", "sm", "variant", "neutral"),
                        "body", ui("BoldText", "vb3", "variant", "text", "value", "Travel Dev Kit", "subtext", "65W GaN charger + split board", "size", "md"))
        ));

        UINode displayCard = ui("Card", "disp-c", "variant", "card", "children", List.of(
                ui("EntityList", "el-1",
                        "header", Map.of("left", "Line Item", "right", "Amount"),
                        "rows", List.of(
                                Map.of("left", "Base Fare (Premium Economy)", "right", "$1,190.00", "rightVariant", "number"),
                                Map.of("left", "Taxes & Airport Fees", "right", "$152.00", "rightVariant", "number")
                        ),
                        "footer", Map.of("left", "Estimated Total", "right", "$1,342.00", "rightVariant", "number")),
                ui("ListBlock", "lb-1", "variant", "number", "size", "default", "items", List.of(
                        ui("ListItem", "li1", "title", "Compare Studio Pro 16 vs Desktop Mini", "subtitle", "Gradle compile benchmarks & thermal profile", "actionLabel", "Compare", "action", SAMPLE_ACTION),
                        ui("ListItem", "li2", "title", "Check Enterprise Volume Pricing", "subtitle", "10+ seats with zero-touch MDM enrollment", "actionLabel", "Inquire", "action", SAMPLE_ACTION)
                ))
        ));

        return ctx.render(ui("Stack", "td-root", "direction", "column", "gap", "l",
                "children", List.of(overview, tableCard, composite, visual, displayCard)));
    }

    // ── Sheet 4: Plotter Charts (All 13 chart types) ─────────────────────────

    private Node buildCharts(FakeRenderContext ctx) {
        UINode s1 = ui("Series", "s1", "category", "US East", "values", List.of(34, 41, 46, 52, 49, 54));
        UINode s2 = ui("Series", "s2", "category", "EU West", "values", List.of(112, 118, 129, 165, 148, 142));
        UINode s3 = ui("Series", "s3", "category", "Q4 Actual", "values", List.of(92, 88, 79, 85, 91));
        UINode s4 = ui("Series", "s4", "category", "Q3 Baseline", "values", List.of(78, 84, 72, 76, 82));

        UINode row1 = ui("Stack", "ch-r1", "direction", "row", "gap", "m", "children", List.of(
                ui("Card", "c-line", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-line", "heading", "LineChart", "description", "Response time by region"),
                        ui("LineChart", "lc-1", "labels", List.of("09:00", "10:00", "11:00", "12:00", "13:00", "14:00"),
                                "series", List.of(s1, s2), "xLabel", "UTC Hour", "yLabel", "P99 (ms)", "height", 230)
                )),
                ui("Card", "c-area", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-area", "heading", "AreaChart", "description", "Recurring revenue · July–December"),
                        ui("AreaChart", "ac-1", "labels", List.of("Jul", "Aug", "Sep", "Oct", "Nov", "Dec"),
                                "series", List.of(
                                        ui("Series", "as1", "category", "New MRR", "values", List.of(310, 350, 390, 420, 480, 530)),
                                        ui("Series", "as2", "category", "Expansion", "values", List.of(120, 140, 165, 200, 235, 275))
                                ), "xLabel", "Month", "yLabel", "MRR ($k)", "height", 230)
                ))
        ));

        UINode row2 = ui("Stack", "ch-r2", "direction", "row", "gap", "m", "children", List.of(
                ui("Card", "c-bar", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-bar", "heading", "BarChart (Grouped)", "description", "Pod readiness by region"),
                        ui("BarChart", "bc-1", "labels", List.of("us-east", "us-west", "eu-west", "ap-south"),
                                "series", List.of(
                                        ui("Series", "bs1", "category", "Healthy Pods", "values", List.of(48, 32, 26, 18)),
                                        ui("Series", "bs2", "category", "Warming", "values", List.of(4, 3, 9, 2))
                                ), "variant", "grouped", "xLabel", "Region", "yLabel", "Pods", "height", 266)
                )),
                ui("Card", "c-hbar", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-hbar", "heading", "HorizontalBarChart", "description", "Regional ARR distribution"),
                        ui("HorizontalBarChart", "hbc-1", "labels", List.of("LATAM", "Nordics", "APAC", "Europe", "N. America"),
                                "series", List.of(ui("Series", "hbs1", "category", "ARR ($k)", "values", List.of(240, 410, 620, 1380, 2440))),
                                "xLabel", "ARR ($k)")
                ))
        ));

        UINode row3 = ui("Stack", "ch-r3", "direction", "row", "gap", "m", "children", List.of(
                ui("Card", "c-radar", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-radar", "heading", "RadarChart", "description", "Quarterly scores · Relative to peak"),
                        ui("RadarChart", "rc-1", "labels", List.of("Speed", "Reliability", "DX", "Docs", "Security"),
                                "series", List.of(s3, s4))
                )),
                ui("Card", "c-donut", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-donut", "heading", "PieChart (Donut)", "description", "Visits by referral source"),
                        ui("PieChart", "pc-1", "labels", List.of("Organic", "Docs", "GitHub", "Referrals"),
                                "values", List.of(42, 26, 20, 12), "variant", "donut", "appearance", "circular")
                )),
                ui("Card", "c-radial", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-radial", "heading", "RadialChart", "description", "Score by category"),
                        ui("RadialChart", "rad-1", "labels", List.of("Enterprise", "SDK", "Latency", "NPS"),
                                "values", List.of(96, 100, 88, 91))
                ))
        ));

        UINode row4 = ui("Stack", "ch-r4", "direction", "row", "gap", "m", "children", List.of(
                ui("Card", "c-ssb", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-ssb", "heading", "SingleStackedBarChart", "description", "Share of accounts"),
                        ui("SingleStackedBarChart", "ssb-1", "labels", List.of("Enterprise", "Mid-Market", "Self-Serve", "Starter"),
                                "values", List.of(46, 28, 18, 8)),
                        ui("Table", "allocation", "columns", List.of(
                                ui("Col", "segment", "label", "Segment", "data", List.of("Enterprise", "Mid-Market", "Self-Serve", "Starter")),
                                ui("Col", "accounts", "label", "Accounts", "type", "number", "data", List.of(230, 140, 90, 40))
                        ))
                )),
                ui("Card", "c-scat", "variant", "card", "children", List.of(
                        ui("InlineHeader", "h-scat", "heading", "ScatterChart", "description", "Expansion by active users"),
                        ui("ScatterChart", "sc-1", "xLabel", "Weekly Active", "yLabel", "Expansion %", "datasets", List.of(
                                ui("ScatterSeries", "scs1", "name", "Enterprise", "points", List.of(
                                        ui("Point", "p1", "x", 18, "y", 112),
                                        ui("Point", "p2", "x", 34, "y", 128),
                                        ui("Point", "p3", "x", 52, "y", 142)
                                )),
                                ui("ScatterSeries", "scs2", "name", "Mid-Market", "points", List.of(
                                        ui("Point", "p4", "x", 12, "y", 98),
                                        ui("Point", "p5", "x", 27, "y", 115),
                                        ui("Point", "p6", "x", 41, "y", 124)
                                ))
                        ))
                ))
        ));

        return ctx.render(ui("Stack", "ch-root", "direction", "column", "gap", "l",
                "children", List.of(row1, row2, row3, row4)));
    }

    // ── Sheet 5: Interactive States, Streaming Pending & Edge Cases ──────────

    private Node buildStatesAndEdgeCases(FakeRenderContext ctx) {
        VBox root = new VBox(16);

        // 1. Interaction states matrix (normal, hover, focused, pressed, disabled)
        VBox statesCard = new VBox(12);
        statesCard.getStyleClass().addAll("openui-card", "openui-card-card", "openui-card-inner");
        statesCard.getChildren().add(ctx.render(ui("InlineHeader", "st-ih", "heading", "Interactive States Matrix",
                "description", "Buttons and text fields · Rest, hover, keyboard focus, press and disabled")));

        HBox btnStates = new HBox(8);
        btnStates.getChildren().addAll(
                styledBtn(ctx, "st-b1", "Primary Rest", "primary", null, false),
                styledBtn(ctx, "st-b2", "Primary Hover", "primary", "hover", false),
                styledBtn(ctx, "st-b3", "Primary Focus", "primary", "focused", false),
                styledBtn(ctx, "st-b4", "Primary Pressed", "primary", "armed", false),
                styledBtn(ctx, "st-b5", "Primary Disabled", "primary", null, true),
                styledBtn(ctx, "st-b6", "Secondary Hover", "secondary", "hover", false),
                styledBtn(ctx, "st-b7", "Secondary Focus", "secondary", "focused", false)
        );

        HBox inputStates = new HBox(12);
        Node inRest = ctx.render(ui("Input", "st-in1", "name", "i1", "value", "Nominal value"));
        Node inFocus = ctx.render(ui("Input", "st-in2", "name", "i2", "value", "Focused input (vermilion)"));
        inFocus.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), true);
        Node inErr = ctx.render(ui("Input", "st-in3", "name", "i3", "value", "Invalid token"));
        inErr.getStyleClass().add("openui-input-error");
        Node inDis = ctx.render(ui("Input", "st-in4", "name", "i4", "value", "Read-only disabled"));
        inDis.setDisable(true);
        for (Node n : List.of(inRest, inFocus, inErr, inDis)) {
            HBox.setHgrow(n, javafx.scene.layout.Priority.ALWAYS);
            inputStates.getChildren().add(n);
        }
        statesCard.getChildren().addAll(btnStates, inputStates);

        // 2. Streaming-pending controls + empty / mid-stream charts & tables
        FakeRenderContext streamCtx = new FakeRenderContext(registry);
        streamCtx.theme = ctx.theme;
        streamCtx.formScope = new FakeRenderContext.FakeFormScope("stream");
        streamCtx.streaming = true;

        Node streamCard = streamCtx.render(ui("Card", "st-stream", "variant", "card", "children", List.of(
                ui("InlineHeader", "st-sih", "heading", "Streaming / Pending & Empty States",
                        "description", "Actions wait for the stream to finish. Text entry stays available."),
                ui("Buttons", "st-sb", "direction", "row", "buttons", List.of(
                        ui("Button", "st-sb1", "label", "Pending Primary", "variant", "primary", "size", "small"),
                        ui("Button", "st-sb2", "label", "Pending Secondary", "variant", "secondary", "size", "small")
                )),
                ui("Input", "st-live", "name", "note", "value", "Notes for the next shift"),
                ui("Stack", "st-empty-row", "direction", "row", "gap", "m", "children", List.of(
                        ui("LineChart", "st-elc", "labels", List.of("09:00"), "series", List.of(
                                ui("Series", "st-no-values", "category", "RPS", "values", List.of())), "xLabel", "Time", "yLabel", "Metric", "height", 170),
                        ui("PieChart", "st-epc", "labels", List.of(), "values", List.of(), "variant", "donut"),
                        ui("RadarChart", "st-erc", "labels", List.of("A", "B"), "series", List.of())
                )),
                ui("Table", "st-etbl", "columns", List.of(
                        ui("Col", "ec1", "label", "Service", "data", List.of(), "type", "string"),
                        ui("Col", "ec2", "label", "Throughput", "data", List.of(), "type", "number")
                ))
        )));

        // 3. Long text wrapping stress test
        Node wrapCard = ctx.render(ui("Card", "st-wrap", "variant", "card", "children", List.of(
                ui("InlineHeader", "st-wih",
                        "heading", "Regional failover report — Traffic routing, certificate checks and service latency across the Atlantic",
                        "description", "Inspect the service identifiers and the longer notes alongside the right-aligned latency readings."),
                ui("Callout", "st-wcal", "variant", "warning",
                        "title", "Multi-Cluster Failover Advisory Affecting North America and Western Europe Edge Ingress Nodes",
                        "description", "Traffic shifted from `eu-west-1` to `us-east-1` with **zero dropped packets** while auto-remediation verified certificate chains across 42 regional POPs and synchronized distributed state snapshots."),
                ui("Table", "st-wtbl", "columns", List.of(
                        ui("Col", "wc1", "label", "Subsystem Specification", "type", "string", "data", List.of(
                                "distributed-consensus-raft-coordinator-primary-shard-alpha",
                                "realtime-telemetry-ingestion-pipeline-high-throughput-worker"
                        )),
                        ui("Col", "wc2", "label", "Notes", "type", "string", "data", List.of(
                                "The coordinator resumed writes after the replacement node replayed the transaction log and confirmed the new leader.",
                                "Events queued during the handover have now reached the archive."
                        )),
                        ui("Col", "wc3", "label", "P99 (ms)", "type", "number", "data", List.of(142.5, 89.25))
                ))
        )));

        Node settled = ctx.render(ui("Card", "st-finished", "variant", "card", "children", List.of(
                ui("InlineHeader", "st-finished-header", "heading", "Stream complete · Empty result"),
                ui("Stack", "st-results", "direction", "row", "gap", "m", "children", List.of(
                        ui("AreaChart", "st-final-chart", "labels", List.of(), "series", List.of()),
                        ui("Table", "st-final-table", "columns", List.of(
                                ui("Col", "st-final-service", "label", "Service", "data", List.of())
                        ))
                ))
        )));
        root.getChildren().addAll(statesCard, streamCard, settled, wrapCard);
        return root;
    }

    private Node styledBtn(FakeRenderContext ctx, String key, String label, String variant, String pseudo, boolean disabled) {
        Node n = ctx.render(ui("Button", key, "label", label, "variant", variant, "size", "small"));
        if (pseudo != null) n.pseudoClassStateChanged(PseudoClass.getPseudoClass(pseudo), true);
        if (disabled) n.setDisable(true);
        return n;
    }

    private static UINode ui(String type, String key, Object... kv) {
        return new UINode(type, key, MapProps.of(kv));
    }

    private static BufferedImage toBuffered(WritableImage image) {
        int w = (int) image.getWidth(), h = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                buffered.setRGB(x, y, reader.getArgb(x, y));
            }
        }
        return buffered;
    }
}
