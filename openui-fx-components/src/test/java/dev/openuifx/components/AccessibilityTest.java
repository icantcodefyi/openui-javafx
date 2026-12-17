package dev.openuifx.components;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.support.PlotterMotion;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.Chart;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies screen-reader accessibility across all 82 standard OpenUI components:
 * focus-traversable controls, images, charts, headers, stat/KPI cards, decorative
 * nodes, keyboard activation for custom controls, and in-place streaming updates.
 */
class AccessibilityTest {

    private static final Path REPORT_FILE = Path.of("build/reports/accessibility.json");
    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        ComponentFonts.ensureLoaded();
        registry = StandardComponents.createRegistry();
    }

    @Test
    void all82ComponentsPassAccessibilityAudit() {
        FxTestSupport.runOnFxAndWait(() -> {
            int componentsAudited = 0;
            int focusableTotal = 0;
            int focusableNamed = 0;
            int imagesTotal = 0;
            int imagesDescribed = 0;
            int chartsTotal = 0;
            int chartsDescribed = 0;

            List<String> failures = new ArrayList<>();

            for (String type : StandardComponents.ALL_COMPONENT_NAMES) {
                FakeRenderContext ctx = new FakeRenderContext(registry);
                ctx.formScope = new FakeRenderContext.FakeFormScope("a11yForm");
                ctx.state.put("showModal", true);
                ctx.state.put("showToast", true);
                ctx.state.put("name", "Ada");

                UINode sample = StandardComponentsRenderTest.buildSampleNode(type);
                Node rendered = ctx.render(sample);
                assertNotNull(rendered, "render() returned null for " + type);

                // Mount in a real Scene with CSS + layout so control skins are instantiated
                VBox host = new VBox(rendered);
                host.getStyleClass().addAll("openui-fx", "openui-root");
                Scene scene = new Scene(host, 960, 720);
                scene.getStylesheets().add(StandardComponents.stylesheetUrl());
                host.applyCss();
                host.layout();

                AuditCounts counts = new AuditCounts();
                walkSceneGraph(type, rendered, false, false, counts, failures);

                componentsAudited++;
                focusableTotal += counts.focusableTotal;
                focusableNamed += counts.focusableNamed;
                imagesTotal += counts.imagesTotal;
                imagesDescribed += counts.imagesDescribed;
                chartsTotal += counts.chartsTotal;
                chartsDescribed += counts.chartsDescribed;
            }

            int mediaTotal = imagesTotal + chartsTotal;
            int mediaDescribed = imagesDescribed + chartsDescribed;
            String summary = focusableNamed + "/" + focusableTotal + " focusable controls named, "
                    + mediaDescribed + "/" + mediaTotal + " images and charts described";
            System.out.println("Accessibility audit (" + componentsAudited + " components): " + summary);

            writeJsonReport(componentsAudited, focusableTotal, focusableNamed,
                    imagesTotal, imagesDescribed, chartsTotal, chartsDescribed, summary);

            assertEquals(82, componentsAudited, "Must audit all 82 standard components");
            assertTrue(focusableTotal > 0, "Expected focusable controls across the 82 components");
            assertTrue(mediaTotal > 0, "Expected images and charts across the 82 components");
            assertTrue(failures.isEmpty(), "Accessibility violations:\n - " + String.join("\n - ", failures));
            assertEquals(focusableTotal, focusableNamed);
            assertEquals(mediaTotal, mediaDescribed);
        });
    }

    @Test
    void streamingUpdatesRefreshAccessibleTextInPlace() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("stream");
            ctx.streaming = true;

            // 1. Button label updates in place
            Node btn1 = ctx.render(ui("Button", "b1", "label", "Sub"));
            assertEquals("Sub", btn1.getAccessibleText());
            Node btn2 = ctx.render(ui("Button", "b1", "label", "Submit order"));
            assertSame(btn1, btn2);
            assertEquals("Submit order", btn2.getAccessibleText());

            // 2. IconButton name updates in place
            Node ib1 = ctx.render(ui("IconButton", "ib1", "name", "Ref"));
            assertEquals("Ref", ib1.getAccessibleText());
            Node ib2 = ctx.render(ui("IconButton", "ib1", "name", "Refresh telemetry"));
            assertSame(ib1, ib2);
            assertEquals("Refresh telemetry", ib2.getAccessibleText());

            // 3. CardHeader & InlineHeader headings update in place
            Node ch1 = ctx.render(ui("CardHeader", "ch1", "title", "Met", "subtitle", "Live"));
            Label chTitle = (Label) ch1.lookup(".openui-card-header-title");
            assertEquals(AccessibleRole.TEXT, chTitle.getAccessibleRole());
            assertEquals("heading", chTitle.getAccessibleRoleDescription());
            assertEquals("Met", chTitle.getAccessibleText());
            Node ch2 = ctx.render(ui("CardHeader", "ch1", "title", "Metrics", "subtitle", "Live"));
            assertSame(ch1, ch2);
            assertEquals("Metrics", chTitle.getAccessibleText());

            // 4. FormControl + Input updates accessibleText and accessibleHelp (hint + error)
            UINode inNode = ui("Input", "in1", "name", "email", "placeholder", "you@lab.org");
            Node fc1 = ctx.render(ui("FormControl", "fc1", "label", "Work", "hint", "Corporate address", "input", inNode));
            TextField tf = findFirst(fc1, TextField.class);
            assertNotNull(tf);
            assertEquals("Work", tf.getAccessibleText());
            assertEquals("Corporate address", tf.getAccessibleHelp());

            ctx.formScope.errors.put("email", "Invalid domain");
            Node fc2 = ctx.render(ui("FormControl", "fc1", "label", "Work Email", "hint", "Corporate address", "input", inNode));
            assertSame(fc1, fc2);
            assertSame(tf, findFirst(fc2, TextField.class));
            assertEquals("Work Email", tf.getAccessibleText());
            assertTrue(tf.getAccessibleHelp().contains("Invalid domain"));
            assertTrue(tf.getAccessibleHelp().contains("Corporate address"));

            ctx.formScope.errors.remove("email");
            ctx.render(ui("FormControl", "fc1", "label", "Work Email", "hint", "Corporate address", "input", inNode));
            assertEquals("Corporate address", tf.getAccessibleHelp());

            // 5. Image alt updates in place
            Node img1 = ctx.render(ui("Image", "im1", "src", "", "alt", "Kyot"));
            assertEquals(AccessibleRole.IMAGE_VIEW, img1.getAccessibleRole());
            assertEquals("Kyot", img1.getAccessibleText());
            Node img2 = ctx.render(ui("Image", "im1", "src", "", "alt", "Kyoto station map"));
            assertSame(img1, img2);
            assertEquals("Kyoto station map", img2.getAccessibleText());

            // 6. BarChart transitions from no samples to populated summary in place
            Node chart1 = ctx.render(ui("BarChart", "bc1",
                    "labels", List.of("Q1", "Q2"),
                    "series", List.of(ui("Series", "s1", "category", "Revenue", "values", List.of()))));
            assertEquals("Bar chart", chart1.getAccessibleText(), "nothing invented while streaming");
            ctx.streaming = false;
            Node chart2 = ctx.render(ui("BarChart", "bc1",
                    "labels", List.of("Q1", "Q2"),
                    "series", List.of(ui("Series", "s1", "category", "Revenue", "values", List.of(120, 240)))));
            assertSame(chart1, chart2);
            assertTrue(chart2.getAccessibleText().contains("Bar chart"));
            assertTrue(chart2.getAccessibleText().contains("1 series"));
            assertTrue(chart2.getAccessibleText().contains("Revenue"));

            // 7. KPI / Stat card (OverviewCardItem) updates "label: value" in place
            Node kpi1 = ctx.render(ui("OverviewCardItem", "kpi1", "id", "1",
                    "top", ui("IconText", "kt1", "title", "Throughput"),
                    "bottom", ui("MetricIndicatorInline", "km1", "value", "120")));
            assertEquals("Throughput: 120", kpi1.getAccessibleText());
            Node kpi2 = ctx.render(ui("OverviewCardItem", "kpi1", "id", "1",
                    "top", ui("IconText", "kt1", "title", "Throughput"),
                    "bottom", ui("MetricIndicatorInline", "km1", "value", "48,920")));
            assertSame(kpi1, kpi2);
            assertEquals("Throughput: 48,920", kpi2.getAccessibleText());
        });
    }

    @Test
    void customControlsSupportRolesAndKeyboardActivation() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("kb");
            ActionRef act = () -> "ToAssistant(\"Open\")";

            // 1. SwitchGroup custom toggle responds to Space and reports SELECTED
            Node swg = ctx.render(ui("SwitchGroup", "swg1", "name", "prefs", "items", List.of(
                    ui("SwitchItem", "sw1", "name", "mfa", "label", "Hardware MFA", "description", "Require FIDO2", "defaultChecked", false)
            )));
            Node toggle = swg.lookup(".openui-switch-track");
            assertNotNull(toggle);
            assertTrue(toggle.isFocusTraversable());
            assertEquals(AccessibleRole.CHECK_BOX, toggle.getAccessibleRole());
            assertEquals("switch", toggle.getAccessibleRoleDescription());
            assertEquals("Hardware MFA", toggle.getAccessibleText());
            assertEquals("Require FIDO2", toggle.getAccessibleHelp());
            assertEquals(Boolean.FALSE, toggle.queryAccessibleAttribute(AccessibleAttribute.SELECTED));

            fireKeyPress(toggle, KeyCode.SPACE);
            assertEquals(Boolean.TRUE, toggle.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            fireKeyPress(toggle, KeyCode.ENTER);
            assertEquals(Boolean.FALSE, toggle.queryAccessibleAttribute(AccessibleAttribute.SELECTED));

            // 2. Chips custom toggle responds to Space and reports SELECTED
            Node chips = ctx.render(ui("Chips", "ch1", "name", "filters", "type", "multiple", "items", List.of(
                    ui("ChipItem", "c1", "value", "cpu", "label", "CPU Load")
            )));
            Node chip = chips.lookup(".openui-chip");
            assertNotNull(chip);
            assertTrue(chip.isFocusTraversable());
            assertEquals(AccessibleRole.TOGGLE_BUTTON, chip.getAccessibleRole());
            assertEquals("CPU Load", chip.getAccessibleText());
            assertEquals(Boolean.FALSE, chip.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            fireKeyPress(chip, KeyCode.SPACE);
            Node chipAfter = chips.lookup(".openui-chip");
            assertEquals(Boolean.TRUE, chipAfter.queryAccessibleAttribute(AccessibleAttribute.SELECTED));

            // 3. OptionCards custom toggle responds to Enter and reports RADIO_BUTTON + SELECTED
            Node optCards = ctx.render(ui("OptionCards", "oc1", "name", "tier", "type", "single", "items", List.of(
                    ui("OptionCard", "o1", "value", "pro", "title", "Pro Plan", "subtitle", "Unlimited seats")
            )));
            Node optCard = optCards.lookup(".openui-option-card");
            assertNotNull(optCard);
            assertTrue(optCard.isFocusTraversable());
            assertEquals(AccessibleRole.RADIO_BUTTON, optCard.getAccessibleRole());
            assertEquals("Pro Plan", optCard.getAccessibleText());
            assertEquals("Unlimited seats", optCard.getAccessibleHelp());
            assertEquals(Boolean.FALSE, optCard.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            fireKeyPress(optCard, KeyCode.ENTER);
            Node optCardAfter = optCards.lookup(".openui-option-card");
            assertEquals(Boolean.TRUE, optCardAfter.queryAccessibleAttribute(AccessibleAttribute.SELECTED));

            // 4. Accordion header reports BUTTON + EXPANDED and toggles via Space
            Node acc = ctx.render(ui("Accordion", "acc1", "items", List.of(
                    ui("AccordionItem", "a1", "value", "sec1", "trigger", "Security Controls",
                            "content", List.of(ui("TextContent", "at1", "text", "Details")))
            )));
            Node accHdr = acc.lookup(".openui-accordion-trigger");
            assertNotNull(accHdr);
            assertTrue(accHdr.isFocusTraversable());
            assertEquals(AccessibleRole.BUTTON, accHdr.getAccessibleRole());
            assertEquals("Security Controls", accHdr.getAccessibleText());
            assertEquals(Boolean.TRUE, accHdr.queryAccessibleAttribute(AccessibleAttribute.EXPANDED));
            fireKeyPress(accHdr, KeyCode.SPACE);
            Node accHdrAfter = acc.lookup(".openui-accordion-trigger");
            assertEquals(Boolean.FALSE, accHdrAfter.queryAccessibleAttribute(AccessibleAttribute.EXPANDED));

            // 5. Tabs triggers report TAB_ITEM + SELECTED
            Node tabs = ctx.render(ui("Tabs", "t1", "items", List.of(
                    ui("TabItem", "ti1", "value", "one", "trigger", "Overview", "content", List.of()),
                    ui("TabItem", "ti2", "value", "two", "trigger", "Details", "content", List.of())
            )));
            List<Button> tabButtons = findAll(tabs, Button.class);
            assertEquals(2, tabButtons.size());
            assertEquals(AccessibleRole.TAB_ITEM, tabButtons.get(0).getAccessibleRole());
            assertEquals("Overview", tabButtons.get(0).getAccessibleText());
            assertEquals(Boolean.TRUE, tabButtons.get(0).queryAccessibleAttribute(AccessibleAttribute.SELECTED));
            assertEquals(Boolean.FALSE, tabButtons.get(1).queryAccessibleAttribute(AccessibleAttribute.SELECTED));

            // 6. Clickable ListItem gets focusTraversable, BUTTON role, and Space/Enter activation
            Node listItem = ctx.render(ui("ListItem", "li1", "title", "Inspect Logs",
                    "subtitle", "Last 24h", "actionLabel", "Open", "action", act));
            assertTrue(listItem.isFocusTraversable());
            assertEquals(AccessibleRole.BUTTON, listItem.getAccessibleRole());
            assertEquals("Inspect Logs, Open", listItem.getAccessibleText());
            assertEquals("Last 24h", listItem.getAccessibleHelp());
            fireKeyPress(listItem, KeyCode.ENTER);
            assertEquals(1, ctx.dispatched.size());

            // 7. Clickable CardBlock tiles get focusTraversable, BUTTON role, and Space activation
            Node cardBlock = ctx.render(ui("SnippetCardBlock", "scb1", "action", act, "items", List.of(
                    ui("SnippetCardItem", "sci1", "id", "1",
                            "lhs", ui("IconText", "it1", "title", "Latency"),
                            "rhs", ui("BoldText", "bt1", "value", "18 ms"))
            )));
            Node clickableTile = cardBlock.lookup(".openui-card-tile-clickable");
            assertNotNull(clickableTile);
            assertTrue(clickableTile.isFocusTraversable());
            assertEquals(AccessibleRole.BUTTON, clickableTile.getAccessibleRole());
            assertEquals("Latency: 18 ms", clickableTile.getAccessibleText());
            fireKeyPress(clickableTile, KeyCode.SPACE);
            assertEquals(2, ctx.dispatched.size());
        });
    }

    @Test
    void headersStatCardsLinksAndDecorativeNodesFollowContract() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);

            // Card drafting overlay and corner ticks are decorative and non-focusable
            Node card = ctx.render(ui("Card", "c1", "variant", "card", "children", List.of(
                    ui("InlineHeader", "ih1", "heading", "System Health", "description", "Live telemetry"),
                    ui("Separator", "sep1", "orientation", "horizontal"),
                    ui("MarkDownRenderer", "md1", "textMarkdown",
                            "## Overview\nRead [API docs](https://openui.dev/docs) for details.\n---")
            )));
            PlotterMotion.DraftingOverlay overlay = findFirst(card, PlotterMotion.DraftingOverlay.class);
            assertNotNull(overlay);
            assertFalse(overlay.isFocusTraversable());
            for (Line line : findAll(overlay, Line.class)) {
                assertFalse(line.isFocusTraversable());
                assertNull(line.getAccessibleText());
            }

            // InlineHeader uses TEXT role + heading marker and preserves natural case in accessibleText
            Label ihHeading = (Label) card.lookup(".openui-inline-header-heading");
            assertNotNull(ihHeading);
            assertEquals(AccessibleRole.TEXT, ihHeading.getAccessibleRole());
            assertEquals("heading", ihHeading.getAccessibleRoleDescription());
            assertEquals("System Health", ihHeading.getAccessibleText());

            // Markdown heading uses TEXT role + heading level marker
            Node mdHeading = card.lookup(".openui-md-heading");
            assertNotNull(mdHeading);
            assertEquals(AccessibleRole.TEXT, mdHeading.getAccessibleRole());
            assertEquals("heading level 2", mdHeading.getAccessibleRoleDescription());
            assertEquals("Overview", mdHeading.getAccessibleText());

            // Markdown Hyperlink has accessibleText and URL accessibleHelp
            Hyperlink link = findFirst(card, Hyperlink.class);
            assertNotNull(link);
            assertTrue(link.isFocusTraversable());
            assertEquals("API docs", link.getAccessibleText());
            assertEquals("https://openui.dev/docs", link.getAccessibleHelp());

            // Separators are decorative and non-focusable
            for (Separator sep : findAll(card, Separator.class)) {
                assertFalse(sep.isFocusTraversable());
                assertNull(sep.getAccessibleText());
            }

            // Stat / KPI cards read as "label: value"
            Node snippet = ctx.render(ui("SnippetCardItem", "s1", "id", "1",
                    "lhs", ui("IconText", "it", "title", "Active Nodes"),
                    "rhs", ui("BoldText", "bt", "value", "42")));
            assertEquals("Active Nodes: 42", snippet.getAccessibleText());
        });
    }

    @Test
    void variantModesAndAdditionalControlsPassAccessibilityAudit() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.formScope = new FakeRenderContext.FakeFormScope("variants");
            ctx.formScope.errors.put("window", "Select a valid range");
            ActionRef act = () -> "ToAssistant(\"Go\")";

            List<UINode> variants = List.of(
                    ui("FormControl", "v-dp", "label", "Maintenance Window", "hint", "UTC dates",
                            "input", ui("DatePicker", "dp-range", "name", "window", "mode", "range")),
                    ui("Input", "v-pw", "name", "api_token", "type", "password", "placeholder", "API token"),
                    ui("EditableTable", "v-et", "name", "rbac",
                            "columns", List.of(
                                    Map.of("type", "text", "key", "role", "header", "Role Name"),
                                    Map.of("type", "select", "key", "scope", "header", "Scope", "options", List.of(
                                            Map.of("value", "read", "label", "Read"), Map.of("value", "admin", "label", "Admin"))),
                                    Map.of("type", "number", "key", "seats", "header", "Seats"),
                                    Map.of("type", "date-single", "key", "review", "header", "Next Review")
                            ),
                            "data", List.of(Map.of("id", "r1", "values", List.of("SRE", "admin", 4, "2027-01-15")))),
                    ui("Table", "v-tbl-paged", "columns", List.of(
                            ui("Col", "vc1", "label", "Node", "type", "string",
                                    "data", List.of("n1", "n2", "n3", "n4", "n5", "n6", "n7", "n8", "n9", "n10", "n11")))),
                    ui("PieChart", "v-pie-native", "labels", List.of("Direct", "Referral"), "values", List.of(60, 40),
                            "variant", "pie", "appearance", "circular"),
                    ui("PieChart", "v-pie-semi", "labels", List.of("Pass", "Fail"), "values", List.of(90, 10),
                            "variant", "donut", "appearance", "semicircular"),
                    ui("BarChart", "v-bar-stacked", "labels", List.of("Q1", "Q2"), "variant", "stacked",
                            "series", List.of(ui("Series", "vs1", "category", "East", "values", List.of(10, 20)))),
                    ui("HorizontalBarChart", "v-hbar-stacked", "labels", List.of("A", "B"), "variant", "stacked",
                            "series", List.of(ui("Series", "vs2", "category", "West", "values", List.of(5, 15)))),
                    ui("OverviewCardBlock", "v-car-cards", "layout", "carousel", "action", act, "items", List.of(
                            ui("OverviewCardItem", "vo1", "id", "1",
                                    "top", ui("IconText", "vit1", "title", "SLA"),
                                    "bottom", ui("MetricIndicatorInline", "vm1", "value", "99.9%")))),
                    ui("ListBlock", "v-list-img", "variant", "image", "items", List.of(
                            ui("ListItem", "vli1", "title", "Kyoto", "subtitle", "Station",
                                    "image", Map.of("src", "", "alt", "Kyoto map"), "actionLabel", "View", "action", act))),
                    ui("Image", "v-img-blank-alt", "src", "", "alt", ""),
                    ui("MarkDownRenderer", "v-md-links", "textMarkdown",
                            "# Title\nVisit [OpenUI](https://openui.dev) and check `status`.\n> Quote\n---\n| K | V |\n| --- | ---: |\n| A | 1 |"),
                    ui("FormControl", "v-sl-range", "label", "Budget Range", "hint", "USD",
                            "input", ui("Slider", "sl-r", "name", "budget", "variant", "discrete", "min", 0, "max", 100, "step", 10, "defaultValue", List.of(20, 80))),
                    ui("LineChart", "v-lc-step", "labels", List.of("A", "B", "C"), "variant", "step",
                            "series", List.of(ui("Series", "vlc1", "category", "Step", "values", List.of(10, 25, 15)))),
                    ui("AreaChart", "v-ac-nat", "labels", List.of("A", "B", "C"), "variant", "natural",
                            "series", List.of(ui("Series", "vac1", "category", "Smooth", "values", List.of(5, 20, 12))))
            );

            List<String> failures = new ArrayList<>();
            AuditCounts counts = new AuditCounts();
            for (UINode node : variants) {
                Node rendered = ctx.render(node);
                VBox host = new VBox(rendered);
                host.getStyleClass().addAll("openui-fx", "openui-root");
                Scene scene = new Scene(host, 960, 720);
                scene.getStylesheets().add(StandardComponents.stylesheetUrl());
                host.applyCss();
                host.layout();
                walkSceneGraph(node.type(), rendered, false, false, counts, failures);
            }
            assertTrue(failures.isEmpty(), "Variant accessibility violations:\n - " + String.join("\n - ", failures));
            assertTrue(counts.focusableTotal > 0);
            assertTrue(counts.imagesTotal + counts.chartsTotal > 0);
        });
    }

    // ── Scene-graph audit walker ─────────────────────────────────────────────

    private static final class AuditCounts {
        int focusableTotal;
        int focusableNamed;
        int imagesTotal;
        int imagesDescribed;
        int chartsTotal;
        int chartsDescribed;
    }

    private static void walkSceneGraph(
            String componentType,
            Node node,
            boolean insideImageFrame,
            boolean insideChartContainer,
            AuditCounts counts,
            List<String> failures
    ) {
        if (node == null) return;

        // Decorative checks: drafting overlays, corner ticks, and separators must never be focusable
        if (node instanceof PlotterMotion.DraftingOverlay || node instanceof Separator
                || node.getStyleClass().contains("openui-corner-tick")) {
            if (node.isFocusTraversable()) {
                failures.add(componentType + ": decorative node " + describeNode(node) + " must not be focusTraversable");
            }
        }

        // Focus-traversable control naming check
        if (node.isFocusTraversable()) {
            counts.focusableTotal++;
            boolean named = hasNonBlank(node.getAccessibleText())
                    || (node instanceof Labeled labeled && hasNonBlank(labeled.getText()));
            if (named) {
                counts.focusableNamed++;
            } else {
                failures.add(componentType + ": focusable " + describeNode(node) + " has no accessibleText or label text");
            }
        }

        // Image check
        boolean isImageFrame = node.getStyleClass().contains("openui-image-frame");
        if (isImageFrame) {
            counts.imagesTotal++;
            if (hasNonBlank(node.getAccessibleText())) {
                counts.imagesDescribed++;
            } else {
                failures.add(componentType + ": image frame " + describeNode(node) + " has blank accessibleText");
            }
        } else if (node instanceof ImageView) {
            if (!insideImageFrame) {
                counts.imagesTotal++;
                if (hasNonBlank(node.getAccessibleText())) {
                    counts.imagesDescribed++;
                } else {
                    failures.add(componentType + ": ImageView " + describeNode(node) + " has blank accessibleText");
                }
            } else if (!hasNonBlank(node.getAccessibleText())) {
                failures.add(componentType + ": nested ImageView in " + describeNode(node) + " has blank accessibleText");
            }
        }

        // Chart check
        boolean isChartContainer = node.getStyleClass().contains("openui-chart-container");
        if (isChartContainer) {
            counts.chartsTotal++;
            if (hasNonBlank(node.getAccessibleText())) {
                counts.chartsDescribed++;
            } else {
                failures.add(componentType + ": chart container " + describeNode(node) + " has blank accessibleText");
            }
        } else if (node instanceof Chart || node instanceof Canvas) {
            if (!insideChartContainer) {
                counts.chartsTotal++;
                if (hasNonBlank(node.getAccessibleText())) {
                    counts.chartsDescribed++;
                } else {
                    failures.add(componentType + ": chart/canvas " + describeNode(node) + " has blank accessibleText");
                }
            } else if (!hasNonBlank(node.getAccessibleText())) {
                failures.add(componentType + ": inner chart/canvas " + describeNode(node) + " has blank accessibleText");
            }
        }

        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                walkSceneGraph(componentType, child,
                        insideImageFrame || isImageFrame,
                        insideChartContainer || isChartContainer,
                        counts, failures);
            }
        }
    }

    private static void writeJsonReport(
            int componentsAudited,
            int focusableTotal,
            int focusableNamed,
            int imagesTotal,
            int imagesDescribed,
            int chartsTotal,
            int chartsDescribed,
            String summary
    ) {
        try {
            Files.createDirectories(REPORT_FILE.getParent());
            String json = "{\n"
                    + "  \"componentsAudited\": " + componentsAudited + ",\n"
                    + "  \"focusableControlsTotal\": " + focusableTotal + ",\n"
                    + "  \"focusableControlsNamed\": " + focusableNamed + ",\n"
                    + "  \"imagesTotal\": " + imagesTotal + ",\n"
                    + "  \"imagesDescribed\": " + imagesDescribed + ",\n"
                    + "  \"chartsTotal\": " + chartsTotal + ",\n"
                    + "  \"chartsDescribed\": " + chartsDescribed + ",\n"
                    + "  \"imagesAndChartsTotal\": " + (imagesTotal + chartsTotal) + ",\n"
                    + "  \"imagesAndChartsDescribed\": " + (imagesDescribed + chartsDescribed) + ",\n"
                    + "  \"summary\": \"" + summary.replace("\"", "\\\"") + "\"\n"
                    + "}\n";
            Files.writeString(REPORT_FILE, json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Failed to write accessibility report: " + REPORT_FILE, e);
        }
    }

    private static boolean hasNonBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String describeNode(Node node) {
        return node.getClass().getSimpleName() + node.getStyleClass();
    }

    private static void fireKeyPress(Node target, KeyCode code) {
        KeyEvent event = new KeyEvent(
                KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
        target.fireEvent(event);
    }

    private static UINode ui(String type, String key, Object... kv) {
        return new UINode(type, key, MapProps.of(kv));
    }

    private static <T extends Node> T findFirst(Node root, Class<T> cls) {
        if (cls.isInstance(root)) return cls.cast(root);
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                T found = findFirst(child, cls);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static <T extends Node> List<T> findAll(Node root, Class<T> cls) {
        List<T> result = new ArrayList<>();
        collect(root, cls, result);
        return result;
    }

    private static <T extends Node> void collect(Node root, Class<T> cls, List<T> out) {
        if (cls.isInstance(root)) out.add(cls.cast(root));
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                collect(child, cls, out);
            }
        }
    }
}
