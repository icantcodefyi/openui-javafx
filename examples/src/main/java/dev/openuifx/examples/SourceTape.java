package dev.openuifx.examples;

import javafx.animation.PauseTransition;
import javafx.css.PseudoClass;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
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
    private final Label status = label("", "micro");
    private final VBox lines = style(new VBox(), "listing");
    private final ScrollPane scroll = scroll(lines);
    private final Button copy = button("Copy", "Copy OpenUI Lang", this::copy);
    private String source = "";
    private boolean follow = true;

    SourceTape(Runnable hide) {
        style(this, "tape");
        var header = style(row(12, label("SOURCE", "micro", "heavy"), gap(), copy,
                button("Hide", "Hide source inspector", hide)), "toolbar");
        getChildren().addAll(header, expand(scroll), style(row(4, status), "tape-state"));
        setMinWidth(0);
        scroll.setOnScroll(e -> follow = e.getDeltaY() <= 0 && scroll.getVvalue() >= .99);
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
            children.setAll(label(streaming ? "Waiting for first token…" : "No source yet", "muted", "inset"));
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
        for (int i = 0; i < children.size(); i++)
            children.get(i).pseudoClassStateChanged(ACTIVE, streaming && i >= active);
        status.setText(streaming ? "PARSING   " + name : "OPENUI LANG    /    " + rows.length + " LINES");
        if (follow) scroll.setVvalue(streaming ? 1 : 0);
    }

    private HBox line(int number, String s, boolean cursor) {
        TextFlow flow = expand(new TextFlow());
        flow.setMinWidth(0);
        flow.setLineSpacing(2);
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
        return style(new HBox(12, label(String.valueOf(number), "gutter"), flow), "source-line");
    }
}
