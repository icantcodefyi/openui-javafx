package dev.openuifx.examples;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

/** Drafting sheets and lower margin for the 1280 × 720 composition. */
final class VideoCards {
    private static final Color INK = Color.web("#1A1A18"), SECONDARY = Color.web("#5C5A54"),
            RULE = Color.web("#CFCABD"), PEN = Color.web("#E0482C"), PAPER = Color.web("#F3F0E8");
    private final Pane sheet = new Pane();

    record Results(int programs, int interactions, int components, int total) {
        static Results read(String[] args) throws Exception {
            var xml = DocumentBuilderFactory.newInstance();
            xml.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            var parser = xml.newDocumentBuilder();
            var counts = new HashMap<String, Integer>();
            int total = 0;
            for (int i = 1; i < args.length; i++) {
                try (var files = Files.newDirectoryStream(Path.of(args[i]), "TEST-*.xml")) {
                    for (var file : files) {
                        var suite = parser.parse(file.toFile()).getDocumentElement();
                        for (String attr : new String[]{"skipped", "errors", "failures"}) {
                            if (!"0".equals(suite.getAttribute(attr)))
                                throw new IllegalStateException("Incomplete test run in " + file);
                        }
                        int count = Integer.parseInt(suite.getAttribute("tests"));
                        String name = suite.getAttribute("name");
                        counts.put(name.substring(name.lastIndexOf('.') + 1), count);
                        total += count;
                    }
                }
            }
            return new Results(counts.get("ProgramConformanceTest"), counts.get("InteractionConformanceTest"),
                    counts.get("StandardComponentsRenderTest"), total);
        }
    }

    static HBox caption(Text copy) {
        copy.setFont(Font.font("IBM Plex Mono", 16));
        copy.setFill(PAPER);
        var row = new HBox(15, new Rectangle(3, 19, PEN), copy);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(0, 18, 0, 18));
        row.setStyle("-fx-background-color: #1A1A18");
        row.setMinHeight(46);
        row.setPrefHeight(46);
        return row;
    }

    private VideoCards(String number, String heading) {
        sheet.getStyleClass().add("sheet");
        for (int x = 80; x <= 1200; x += 40)
            for (int y = 80; y <= 560; y += 40) add(new Circle(x, y, .85, RULE));
        for (int x : new int[]{40, 1240}) {
            line(x, 40, x, 680, RULE);
            for (int y : new int[]{40, 680}) {
                line(x - 7, y, x + 7, y, SECONDARY);
                line(x, y - 7, x, y + 7, SECONDARY);
            }
        }
        for (int y : new int[]{40, 600, 680}) line(40, y, 1240, y, RULE);
        for (int x : new int[]{832, 1040}) line(x, 600, x, 680, RULE);
        mono(68, 647, "github.com/icantcodefyi/openui-javafx", 20, INK);
        micro(860, 628, "TRACK");
        mono(860, 658, "RENDERER", 18, INK);
        micro(1068, 628, "SHEET");
        mono(1068, 658, number + " / 02", 18, INK);
        micro(104, 111, "BURN THE CHAT   /   " + heading);
    }

    static Pane title() {
        var card = new VideoCards("01", "OPENUI BUILDATHON");
        var mark = BrandMark.create(226);
        mark.relocate(103, 211);
        card.add(mark);
        var word = (HBox) BrandMark.wordmark();
        word.getChildren().forEach(n -> n.setStyle("-fx-font-size: 112px"));
        word.relocate(366, 173);
        card.add(word);
        card.line(372, 340, 677, 340, PEN);
        card.add(new Circle(677, 340, 3, PEN));
        card.text(370, 405, "OpenUI Lang, rendered as native", 42, INK, "IBM Plex Sans", FontWeight.MEDIUM);
        card.text(370, 459, "JavaFX controls while it streams", 42, INK, "IBM Plex Sans", FontWeight.MEDIUM);
        return card.sheet;
    }

    static Pane end(Results results) {
        var card = new VideoCards("02", "TEST RESULTS");
        var lockup = BrandMark.lockup();
        lockup.relocate(1008, 88);
        card.add(lockup);
        int[] values = {results.programs, results.interactions, results.components, results.total};
        String[] labels = {"LEVEL 1", "LEVEL 2", "COMPONENTS", "TESTS PASSED"};
        for (int i = 0; i < 4; i++) {
            int x = 104 + i * 276;
            int n = values[i];
            card.text(x, 278, i == 3 ? Integer.toString(n) : n + "/" + n, 60, INK, "IBM Plex Mono", FontWeight.BOLD);
            card.micro(x + 3, 317, labels[i]);
            if (i < 3) card.add(new Circle(x + 228, 258, 4, PEN));
        }
        card.line(104, 384, 1176, 384, RULE);
        card.micro(105, 448, "RUN THE PLAYGROUND");
        card.mono(104, 508, "./gradlew :examples:run", 38, INK);
        return card.sheet;
    }

    private void add(Node node) { sheet.getChildren().add(node); }

    private void line(double x, double y, double endX, double endY, Color color) {
        var line = new Line(x, y, endX, endY);
        line.setStroke(color);
        line.setStrokeWidth(color == PEN ? 2 : 1);
        add(line);
    }

    private void micro(int x, int y, String copy) {
        for (int i = 0; i < copy.length(); i++)
            mono(x + i * 10, y, copy.substring(i, i + 1), 13, SECONDARY);
    }

    private void mono(int x, int y, String copy, int size, Color color) {
        text(x, y, copy, size, color, "IBM Plex Mono", FontWeight.NORMAL);
    }

    private void text(int x, int y, String copy, int size, Color color, String family, FontWeight weight) {
        var text = new Text(x, y, copy);
        text.setFont(Font.font(family, weight, size));
        text.setFill(color);
        add(text);
    }
}
