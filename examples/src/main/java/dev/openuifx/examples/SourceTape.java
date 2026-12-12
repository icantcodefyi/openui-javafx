package dev.openuifx.examples;

import javafx.animation.PauseTransition;
import javafx.css.PseudoClass;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.shape.Circle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import java.util.regex.Pattern;

import static dev.openuifx.examples.SheetUI.*;

/** Keep the completed lines mounted. Only the streaming tail is re-typeset. */
final class SourceTape extends VBox {
    private static final Pattern TOKEN = Pattern.compile(
            "\"(?:\\\\.|[^\"\\\\])*+\"?|[$@]?[a-zA-Z_]\\w*|\\d+(?:\\.\\d+)?");
    private static final Pattern ASSIGN = Pattern.compile("^\\s*([$a-zA-Z_]\\w*)\\s*=(?!=)");
    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("parsing");
    private static final PseudoClass ON = PseudoClass.getPseudoClass("on");
    private final Circle dot = style(new Circle(3), "status-dot");
    private final Label status = label("", "micro");
    private final VBox lines = style(new VBox(), "listing");
    private final ScrollPane scroll = scroll(lines);
    private final Button wrapBtn = style(button("Wrap", "Toggle soft line wrap", this::toggleWrap), "toggle");
    private final Button copy = button("Copy", "Copy OpenUI Lang", this::copy);
    private final Button hideBtn;
    private String source = "";
    private String activeName = "";
    private boolean follow = true;
    private boolean wrap = false;

    SourceTape(Runnable hide) {
        style(this, "tape");
        this.hideBtn = button("Hide", "Hide source inspector", hide);
        scroll.setFitToWidth(false);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        var header = style(row(8, label("SOURCE", "micro", "heavy"), gap(), wrapBtn, copy, hideBtn), "toolbar");
        dot.setVisible(false);
        dot.setManaged(false);
        getChildren().addAll(header, expand(scroll), style(row(8, dot, status), "tape-state"));
        setMinWidth(0);
        scroll.setOnScroll(e -> follow = e.getDeltaY() <= 0 && scroll.getVvalue() >= .99);
    }

    void setPresentation(boolean presenting) {
        hideBtn.setVisible(!presenting);
        hideBtn.setManaged(!presenting);
        copy.setVisible(!presenting);
        copy.setManaged(!presenting);
        wrapBtn.setVisible(!presenting);
        wrapBtn.setManaged(!presenting);
    }

    String activeStatement() {
        return activeName;
    }

    private void toggleWrap() {
        wrap = !wrap;
        wrapBtn.pseudoClassStateChanged(ON, wrap);
        scroll.setFitToWidth(wrap);
        if (!source.isEmpty()) {
            String current = source;
            source = "";
            show(current, dot.isVisible());
        }
    }

    private void copy() {
        var content = new ClipboardContent();
        content.putString(source);
        Clipboard.getSystemClipboard().setContent(content);
        copy.setText("Copied");
        var delay = new PauseTransition(Duration.seconds(1));
        delay.setOnFinished(e -> copy.setText("Copy"));
        delay.play();
    }

    void show(String text, boolean streaming) {
        boolean append = !source.isEmpty() && text.startsWith(source);
        source = text;
        copy.setDisable(source.isEmpty());
        var children = lines.getChildren();
        if (!append) {
            children.clear();
            follow = true;
        }
        if (text.isEmpty()) {
            activeName = "";
            dot.setVisible(false);
            dot.setManaged(false);
            children.setAll(label(streaming ? "Waiting for first token…" : "Awaiting OpenUI Lang output", "muted", "inset"));
            status.setText("OPENUI LANG");
            return;
        }
        String[] rows = text.split("\n", -1);
        int from = Math.max(0, children.size() - 1);
        children.remove(from, children.size());
        int active = -1;
        String name = "";
        for (int i = 0; i < rows.length; i++) {
            var match = ASSIGN.matcher(rows[i]);
            if (match.find()) {
                active = i;
                name = match.group(1);
            }
            if (i >= from) children.add(line(i + 1, rows[i], streaming && i == rows.length - 1));
        }
        activeName = streaming ? name : "";
        for (int i = 0; i < children.size(); i++)
            children.get(i).pseudoClassStateChanged(ACTIVE, streaming && i >= active);
        dot.setVisible(streaming);
        dot.setManaged(streaming);
        if (streaming) {
            status.setText("LINE %02d  ·  %s".formatted(rows.length, name.isEmpty() ? "…" : name));
        } else {
            status.setText("OPENUI LANG  ·  " + rows.length + " LINES");
        }
        if (follow) scroll.setVvalue(streaming ? 1 : 0);
    }

    private HBox line(int number, String s, boolean cursor) {
        TextFlow flow = new TextFlow();
        flow.setLineSpacing(2);
        if (wrap) {
            expand(flow);
            flow.setMinWidth(0);
        } else {
            flow.setMinWidth(Region.USE_PREF_SIZE);
        }
        var m = TOKEN.matcher(s);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) flow.getChildren().add(style(new Text(s.substring(last, m.start())), "punct"));
            char first = m.group().charAt(0);
            String token = first == '"' ? "literal" : Character.isUpperCase(first) || first == '@' ? "call"
                    : Character.isDigit(first) ? "number" : "ident";
            flow.getChildren().add(style(new Text(m.group()), token));
            last = m.end();
        }
        if (last < s.length()) flow.getChildren().add(style(new Text(s.substring(last)), "punct"));
        if (cursor) flow.getChildren().add(style(new Text("▍"), "cursor"));
        var gutter = label(String.valueOf(number), "gutter");
        gutter.setMinWidth(28);
        gutter.setPrefWidth(28);
        var row = style(new HBox(10, gutter, flow), "source-line");
        if (!wrap) row.setMinWidth(Region.USE_PREF_SIZE);
        return row;
    }
}
