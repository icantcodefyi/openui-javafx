package dev.openuifx.components.support;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-JavaFX Markdown renderer (no WebView). Supports headings, paragraphs,
 * inline bold/italic/strikethrough/code/links/citations, bullet and numbered lists,
 * blockquotes, horizontal rules, and fenced code blocks.
 */
public final class MarkdownBuilder {

    private static final String PROP_LAST_MD = "openui.markdown.last";

    private static final Pattern INLINE_PATTERN = Pattern.compile(
            "(\\*\\*([^*]+)\\*\\*)" +           // 1,2: **bold**
            "|(\\*([^*]+)\\*)" +                 // 3,4: *italic*
            "|(~~([^~]+)~~)" +                   // 5,6: ~~strike~~
            "|(`([^`]+)`)" +                     // 7,8: `code`
            "|(\\[([^\\]]+)\\]\\(([^)]+)\\))" +  // 9,10,11: [text](url)
            "|(\\[(\\d+)\\])"                    // 12,13: [n] citation
    );

    private MarkdownBuilder() {}

    public static VBox create(String markdown) {
        VBox box = new VBox(6);
        box.getStyleClass().add("openui-markdown");
        update(box, markdown);
        return box;
    }

    public static void update(VBox container, String markdown) {
        String safe = markdown == null ? "" : markdown;
        Object prev = container.getProperties().get(PROP_LAST_MD);
        if (Objects.equals(prev, safe)) {
            return;
        }
        container.getProperties().put(PROP_LAST_MD, safe);
        container.getChildren().setAll(parseBlocks(safe));
    }

    private static List<Node> parseBlocks(String md) {
        List<Node> nodes = new ArrayList<>();
        if (md.isBlank()) return nodes;

        String[] lines = md.replace("\r\n", "\n").split("\n", -1);
        int i = 0;
        StringBuilder para = new StringBuilder();

        while (i < lines.length) {
            String line = lines[i];
            String trimmed = line.trim();

            // Fenced code block
            if (trimmed.startsWith("```")) {
                flushParagraph(para, nodes);
                String lang = trimmed.substring(3).trim();
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !lines[i].trim().startsWith("```")) {
                    if (code.length() > 0) code.append('\n');
                    code.append(lines[i]);
                    i++;
                }
                nodes.add(buildCodeSnippet(lang, code.toString()));
                i++;
                continue;
            }

            // Blank line
            if (trimmed.isEmpty()) {
                flushParagraph(para, nodes);
                i++;
                continue;
            }

            // Horizontal rule
            if (trimmed.matches("^(-{3,}|\\*{3,}|_{3,})$")) {
                flushParagraph(para, nodes);
                Separator sep = new Separator();
                sep.getStyleClass().add("openui-separator");
                AccessibilitySupport.markDecorative(sep);
                nodes.add(sep);
                i++;
                continue;
            }

            // Heading
            if (trimmed.startsWith("#")) {
                int level = 0;
                while (level < trimmed.length() && level < 6 && trimmed.charAt(level) == '#') {
                    level++;
                }
                if (level > 0 && level < trimmed.length() && trimmed.charAt(level) == ' ') {
                    flushParagraph(para, nodes);
                    String text = trimmed.substring(level + 1).trim();
                    TextFlow tf = buildInlineFlow(text);
                    tf.getStyleClass().addAll("openui-md-heading", "openui-md-h" + Math.min(level, 4));
                    AccessibilitySupport.markHeading(tf, stripInlineSyntax(text), level);
                    nodes.add(tf);
                    i++;
                    continue;
                }
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                flushParagraph(para, nodes);
                StringBuilder q = new StringBuilder();
                while (i < lines.length && lines[i].trim().startsWith(">")) {
                    if (q.length() > 0) q.append('\n');
                    String qt = lines[i].trim().substring(1).trim();
                    q.append(qt);
                    i++;
                }
                VBox quoteBox = new VBox(4, buildInlineFlow(q.toString()));
                quoteBox.getStyleClass().add("openui-md-blockquote");
                quoteBox.setAccessibleRoleDescription("quote");
                nodes.add(quoteBox);
                continue;
            }

            // Bullet list
            if (trimmed.matches("^[-*+]\\s+.*")) {
                flushParagraph(para, nodes);
                VBox listBox = new VBox(4);
                listBox.getStyleClass().add("openui-md-list");
                while (i < lines.length && lines[i].trim().matches("^[-*+]\\s+.*")) {
                    String itemText = lines[i].trim().replaceFirst("^[-*+]\\s+", "");
                    listBox.getChildren().add(buildListRow("\u2022", itemText));
                    i++;
                }
                nodes.add(listBox);
                continue;
            }

            // Ordered list
            if (trimmed.matches("^\\d+\\.\\s+.*")) {
                flushParagraph(para, nodes);
                VBox listBox = new VBox(4);
                listBox.getStyleClass().add("openui-md-list");
                int num = 1;
                while (i < lines.length && lines[i].trim().matches("^\\d+\\.\\s+.*")) {
                    String itemText = lines[i].trim().replaceFirst("^\\d+\\.\\s+", "");
                    listBox.getChildren().add(buildListRow(num + ".", itemText));
                    num++;
                    i++;
                }
                nodes.add(listBox);
                continue;
            }

            if (para.length() > 0) para.append(' ');
            para.append(trimmed);
            i++;
        }

        flushParagraph(para, nodes);
        return nodes;
    }

    private static void flushParagraph(StringBuilder para, List<Node> nodes) {
        if (para.length() == 0) return;
        TextFlow tf = buildInlineFlow(para.toString());
        tf.getStyleClass().add("openui-md-paragraph");
        nodes.add(tf);
        para.setLength(0);
    }

    private static HBox buildListRow(String bullet, String itemText) {
        Label marker = new Label(bullet);
        marker.getStyleClass().add("openui-md-bullet");
        marker.setMinWidth(18);
        marker.setFocusTraversable(false);
        if ("\u2022".equals(bullet)) {
            marker.setAccessibleText("");
        }
        TextFlow content = buildInlineFlow(itemText);
        content.getStyleClass().add("openui-md-list-item");
        HBox.setHgrow(content, Priority.ALWAYS);
        HBox row = new HBox(6, marker, content);
        row.setPadding(new Insets(0, 0, 0, 6));
        return row;
    }

    private static VBox buildCodeSnippet(String lang, String code) {
        VBox box = new VBox(4);
        box.getStyleClass().add("openui-codeblock");
        if (lang != null && !lang.isEmpty()) {
            Label header = new Label(lang);
            header.getStyleClass().add("openui-codeblock-lang");
            box.getChildren().add(header);
        }
        Label body = new Label(code);
        body.getStyleClass().add("openui-codeblock-text");
        body.setWrapText(true);
        body.setAccessibleRoleDescription(lang != null && !lang.isEmpty() ? lang + " code block" : "code block");
        box.getChildren().add(body);
        return box;
    }

    private static String stripInlineSyntax(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = INLINE_PATTERN.matcher(text);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            if (m.start() > last) sb.append(text, last, m.start());
            if (m.group(2) != null) sb.append(m.group(2));
            else if (m.group(4) != null) sb.append(m.group(4));
            else if (m.group(6) != null) sb.append(m.group(6));
            else if (m.group(8) != null) sb.append(m.group(8));
            else if (m.group(10) != null) sb.append(m.group(10));
            else if (m.group(13) != null) sb.append('[').append(m.group(13)).append(']');
            last = m.end();
        }
        if (last < text.length()) sb.append(text, last, text.length());
        return sb.toString().trim();
    }

    public static TextFlow buildInlineFlow(String text) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("openui-textflow");
        if (text == null || text.isEmpty()) return flow;

        Matcher m = INLINE_PATTERN.matcher(text);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) {
                Text plain = new Text(text.substring(last, m.start()));
                plain.getStyleClass().add("openui-md-text");
                flow.getChildren().add(plain);
            }
            if (m.group(2) != null) {
                Text bold = new Text(m.group(2));
                bold.getStyleClass().addAll("openui-md-text", "openui-md-bold");
                flow.getChildren().add(bold);
            } else if (m.group(4) != null) {
                Text italic = new Text(m.group(4));
                italic.getStyleClass().addAll("openui-md-text", "openui-md-italic");
                flow.getChildren().add(italic);
            } else if (m.group(6) != null) {
                Text strike = new Text(m.group(6));
                strike.getStyleClass().addAll("openui-md-text", "openui-md-strike");
                strike.setStrikethrough(true);
                flow.getChildren().add(strike);
            } else if (m.group(8) != null) {
                Label code = new Label(m.group(8));
                code.getStyleClass().add("openui-md-inline-code");
                flow.getChildren().add(code);
            } else if (m.group(10) != null) {
                String linkText = m.group(10);
                String linkUrl = m.group(11);
                Hyperlink link = new Hyperlink(linkText);
                link.getStyleClass().add("openui-md-link");
                link.setUserData(linkUrl);
                AccessibilitySupport.setAccessibleText(link, AccessibilitySupport.firstNonBlank(linkText, linkUrl, "Link"));
                AccessibilitySupport.setAccessibleHelp(link, linkUrl);
                flow.getChildren().add(link);
            } else if (m.group(13) != null) {
                Label cite = new Label(m.group(13));
                cite.getStyleClass().add("openui-md-citation");
                flow.getChildren().add(cite);
            }
            last = m.end();
        }
        if (last < text.length()) {
            Text tail = new Text(text.substring(last));
            tail.getStyleClass().add("openui-md-text");
            flow.getChildren().add(tail);
        }
        return flow;
    }
}
