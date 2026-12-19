package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The block level of {@link MarkdownBuilder}: splits lines into headings, paragraphs, lists,
 * quotes, rules, fenced code and GFM tables, and builds the JavaFX node for each block.
 */
final class MarkdownBlocks {

    private static final Pattern RULE_PATTERN = Pattern.compile("^(-{3,}|\\*{3,}|_{3,})$");
    private static final Pattern LIST_LINE_PATTERN = Pattern.compile("^([ \\t]*)([-*+]|(\\d+)\\.)\\s+(.*)$");
    /** A GFM task list marker: {@code [ ]}, {@code [x]} or {@code [X]}, whitespace, then content. */
    private static final Pattern TASK_PATTERN = Pattern.compile("^\\[([ \\txX])][ \\t]+(?=\\S)");
    /** A GFM delimiter cell: one dash or more, with an optional colon on either side. */
    private static final Pattern TABLE_SEP_CELL = Pattern.compile("^:?-+:?$");

    enum Kind { BLANK, CODE, RULE, HEADING, TABLE, QUOTE, LIST, PARAGRAPH }

    private MarkdownBlocks() {}

    static Kind kindAt(String[] lines, int i, boolean gfm) {
        String trimmed = lines[i].trim();
        if (trimmed.isEmpty()) return Kind.BLANK;
        if (trimmed.startsWith("```")) return Kind.CODE;
        if (RULE_PATTERN.matcher(trimmed).matches()) return Kind.RULE;
        if (headingLevel(trimmed) > 0) return Kind.HEADING;
        if (gfm && i + 1 < lines.length && isTableHeader(lines[i], lines[i + 1])) return Kind.TABLE;
        if (trimmed.startsWith(">")) return Kind.QUOTE;
        if (LIST_LINE_PATTERN.matcher(lines[i]).matches()) return Kind.LIST;
        return Kind.PARAGRAPH;
    }

    private static int headingLevel(String trimmed) {
        int level = 0;
        while (level < trimmed.length() && level < 6 && trimmed.charAt(level) == '#') level++;
        return level < trimmed.length() && trimmed.charAt(level) == ' ' ? level : 0;
    }

    static int blockEnd(String[] lines, int start, Kind kind, boolean gfm) {
        int i = start + 1;
        switch (kind) {
            case CODE -> {
                while (i < lines.length && !lines[i].trim().startsWith("```")) i++;
                if (i < lines.length) i++;
            }
            case TABLE -> {
                i++; // Separator
                // As in GFM, any line continues the table until a blank line or another block starts.
                while (i < lines.length && continuesTable(lines, i, gfm)) i++;
            }
            case QUOTE -> {
                while (i < lines.length && lines[i].trim().startsWith(">")) i++;
            }
            case LIST -> {
                while (i < lines.length && LIST_LINE_PATTERN.matcher(lines[i]).matches()) i++;
            }
            case PARAGRAPH -> {
                while (i < lines.length && kindAt(lines, i, gfm) == Kind.PARAGRAPH) i++;
            }
        }
        return i;
    }

    static Node renderBlock(String[] lines, int start, int end, Kind kind,
                                    AtomicReference<RenderContext> ctxRef, boolean breaks, boolean gfm) {
        String trimmed = lines[start].trim();
        return switch (kind) {
            case CODE -> {
                StringBuilder code = new StringBuilder();
                for (int i = start + 1; i < end && !lines[i].trim().startsWith("```"); i++) {
                    if (code.length() > 0) code.append('\n');
                    code.append(lines[i]);
                }
                String info = trimmed.substring(3).trim();
                yield buildCodeSnippet(info.isEmpty() ? "" : info.split("\\s+", 2)[0], code.toString());
            }
            case RULE -> {
                Separator sep = new Separator();
                sep.getStyleClass().add("openui-separator");
                AccessibilitySupport.markDecorative(sep);
                yield sep;
            }
            case HEADING -> {
                int level = headingLevel(trimmed);
                String text = trimmed.substring(level + 1).trim();
                TextFlow tf = MarkdownInline.buildInlineFlow(text, ctxRef, gfm);
                tf.getStyleClass().addAll("openui-md-heading", "openui-md-h" + Math.min(level, 4));
                AccessibilitySupport.markHeading(tf, MarkdownInline.stripInlineSyntax(text, gfm), level);
                yield tf;
            }
            case TABLE -> {
                List<String> headers = splitTableRow(lines[start]);
                List<Pos> alignments = parseTableAlignments(lines[start + 1], headers.size());
                List<List<String>> rows = new ArrayList<>();
                for (int i = start + 2; i < end; i++) rows.add(splitTableRow(lines[i]));
                yield buildMarkdownTable(headers, alignments, rows, ctxRef);
            }
            case QUOTE -> {
                StringBuilder q = new StringBuilder();
                for (int i = start; i < end; i++) {
                    if (q.length() > 0) q.append('\n');
                    q.append(lines[i].trim().substring(1).trim());
                }
                VBox quoteBox = new VBox(4, MarkdownInline.buildInlineFlow(q.toString(), ctxRef, gfm));
                quoteBox.getStyleClass().add("openui-md-blockquote");
                quoteBox.setAccessibleRoleDescription("quote");
                yield quoteBox;
            }
            case LIST -> buildList(lines, start, end, ctxRef, gfm);
            case PARAGRAPH -> {
                StringBuilder para = new StringBuilder(trimmed);
                for (int i = start + 1; i < end; i++) para.append(breaks ? '\n' : ' ').append(lines[i].trim());
                TextFlow tf = MarkdownInline.buildInlineFlow(para.toString(), ctxRef, gfm);
                tf.getStyleClass().add("openui-md-paragraph");
                yield tf;
            }
            case BLANK -> throw new IllegalArgumentException("Blank lines have no node");
        };
    }

    private static VBox buildList(String[] lines, int start, int end, AtomicReference<RenderContext> ctxRef, boolean gfm) {
        VBox listBox = new VBox(4);
        listBox.getStyleClass().add("openui-md-list");
        Map<Integer, Integer> orderedCounters = new HashMap<>();
        for (int i = start; i < end; i++) {
            Matcher lm = LIST_LINE_PATTERN.matcher(lines[i]);
            if (!lm.matches()) throw new IllegalArgumentException("Expected a list item");
            int depth = Math.min(6, countIndentSpaces(lm.group(1)) / 2);
            orderedCounters.keySet().removeIf(d -> d > depth);
            String markerText;
            if (lm.group(3) != null) {
                markerText = orderedCounters.merge(depth, 1, Integer::sum) + ".";
            } else {
                orderedCounters.remove(depth);
                markerText = switch (depth) {
                    case 0 -> "\u2022";
                    case 1 -> "\u25E6";
                    default -> "\u25AA";
                };
            }
            listBox.getChildren().add(buildListRow(markerText, lm.group(3) == null, lm.group(4), depth, ctxRef, gfm));
        }
        return listBox;
    }

    private static int countIndentSpaces(String ws) {
        int n = 0;
        for (int i = 0; i < ws.length(); i++) {
            n += (ws.charAt(i) == '\t') ? 2 : 1;
        }
        return n;
    }

    private static HBox buildListRow(String markerText, boolean bullet, String itemText, int depth,
                                     AtomicReference<RenderContext> ctxRef, boolean gfm) {
        Label marker = new Label(markerText);
        marker.getStyleClass().add("openui-md-bullet");
        marker.setMinWidth(18);
        marker.setFocusTraversable(false);
        // A bullet glyph says nothing to a screen reader; a number does.
        if (bullet) marker.setAccessibleText("");
        // TextContent parses GFM upstream, where a task item keeps its bullet and gains a disabled checkbox.
        Matcher task = TASK_PATTERN.matcher(itemText);
        CheckBox box = null;
        if (gfm && task.find()) {
            itemText = itemText.substring(task.end());
            box = new CheckBox();
            box.setSelected(!task.group(1).isBlank());
            box.setDisable(true);
            box.setFocusTraversable(false);
            box.getStyleClass().add("openui-md-task");
            box.setAccessibleText(MarkdownInline.stripInlineSyntax(itemText, true));
        }
        TextFlow content = MarkdownInline.buildInlineFlow(itemText, ctxRef, gfm);
        content.getStyleClass().add("openui-md-list-item");
        HBox.setHgrow(content, Priority.ALWAYS);
        HBox row = box == null ? new HBox(6, marker, content) : new HBox(6, marker, box, content);
        row.setPadding(new Insets(0, 0, 0, 6 + depth * 18));
        row.getProperties().put("openui.md.list.depth", depth);
        return row;
    }

    // ── GFM pipe table support ───────────────────────────────────────────────

    /**
     * Whether {@code headerLine} and {@code sepLine} start a GFM table: every delimiter cell is
     * {@code -} or more dashes with optional colons, and there are as many as header cells.
     */
    private static boolean isTableHeader(String headerLine, String sepLine) {
        if (headerLine == null || sepLine == null) return false;
        String h = headerLine.trim();
        String s = sepLine.trim();
        if (h.isEmpty() || !s.contains("-")) return false;
        // A line of dashes alone underlines a setext heading, and "- " starts a list item.
        if (!s.contains("|") && !s.contains(":")) return false;
        if (s.startsWith("- ") || s.startsWith("-\t")) return false;
        List<String> sepCells = splitTableRow(s);
        for (String cell : sepCells) {
            if (!TABLE_SEP_CELL.matcher(cell).matches()) return false;
        }
        return splitTableRow(h).size() == sepCells.size();
    }

    private static boolean continuesTable(String[] lines, int i, boolean gfm) {
        Kind kind = kindAt(lines, i, gfm);
        return kind == Kind.PARAGRAPH || kind == Kind.TABLE;
    }

    private static List<String> splitTableRow(String line) {
        String s = line.trim();
        if (s.startsWith("|")) s = s.substring(1);
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.substring(0, s.length() - 1);
        List<String> cells = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (escaped) {
                cur.append(ch);
                escaped = false;
            } else if (ch == '\\') {
                escaped = true;
            } else if (ch == '|') {
                cells.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        cells.add(cur.toString().trim());
        return cells;
    }

    private static List<Pos> parseTableAlignments(String sepLine, int colCount) {
        List<String> sepCells = splitTableRow(sepLine);
        List<Pos> alignments = new ArrayList<>(colCount);
        for (int c = 0; c < colCount; c++) {
            String cell = c < sepCells.size() ? sepCells.get(c).trim() : "---";
            boolean left = cell.startsWith(":");
            boolean right = cell.endsWith(":");
            if (left && right) alignments.add(Pos.CENTER);
            else if (right) alignments.add(Pos.CENTER_RIGHT);
            else alignments.add(Pos.CENTER_LEFT);
        }
        return alignments;
    }

    private static SidewaysScroller buildMarkdownTable(
            List<String> headers,
            List<Pos> alignments,
            List<List<String>> rows,
            AtomicReference<RenderContext> ctxRef
    ) {
        GridPane grid = new GridPane();
        grid.getStyleClass().addAll("openui-table-grid", "openui-md-table");
        grid.setMaxWidth(Double.MAX_VALUE);
        grid.setAccessibleRole(AccessibleRole.TABLE_VIEW);

        int colCount = headers.size();
        for (int c = 0; c < colCount; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setHgrow(Priority.ALWAYS);
            cc.setMinWidth(72);
            cc.setFillWidth(true);
            grid.getColumnConstraints().add(cc);

            Pos align = alignments.get(c);
            String hdrPlain = MarkdownInline.stripInlineSyntax(headers.get(c), true);
            Label hdr = new Label(hdrPlain);
            hdr.getStyleClass().add("openui-table-header-cell");
            hdr.setAccessibleRole(AccessibleRole.TABLE_COLUMN);
            AccessibilitySupport.setAccessibleText(hdr, hdrPlain);
            hdr.setWrapText(true);
            hdr.setMinHeight(Region.USE_PREF_SIZE);
            hdr.setMaxWidth(Double.MAX_VALUE);
            hdr.setAlignment(align);
            if (align != Pos.CENTER_LEFT) hdr.setTextAlignment(textAlignment(align));

            HBox hdrWrap = new HBox(hdr);
            hdrWrap.getStyleClass().add("openui-table-header-row");
            hdrWrap.setAlignment(align);
            HBox.setHgrow(hdr, Priority.ALWAYS);
            grid.add(hdrWrap, c, 0);
        }

        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            boolean isLast = (r == rows.size() - 1);
            for (int c = 0; c < colCount; c++) {
                String cellMd = c < row.size() ? row.get(c) : "";
                Pos align = alignments.get(c);
                TextFlow cellFlow = MarkdownInline.buildInlineFlow(cellMd, ctxRef, true);
                cellFlow.getStyleClass().add("openui-table-cell");
                cellFlow.setAccessibleRole(AccessibleRole.TABLE_CELL);
                if (align != Pos.CENTER_LEFT) cellFlow.setTextAlignment(textAlignment(align));
                HBox.setHgrow(cellFlow, Priority.ALWAYS);

                HBox cellWrap = new HBox(cellFlow);
                cellWrap.getStyleClass().add("openui-table-row");
                if (isLast) cellWrap.getStyleClass().add("openui-table-row-last");
                cellWrap.setAlignment(align);
                grid.add(cellWrap, c, r + 1);
            }
        }

        AccessibilitySupport.setAccessibleText(grid,
                "Markdown table with " + colCount + " columns and " + rows.size() + " rows");
        return new SidewaysScroller(grid);
    }

    private static TextAlignment textAlignment(Pos align) {
        return align == Pos.CENTER_RIGHT ? TextAlignment.RIGHT : align == Pos.CENTER ? TextAlignment.CENTER : TextAlignment.LEFT;
    }

    private static VBox buildCodeSnippet(String lang, String code) {
        // react-ui renders fenced code with its CodeBlock: language "text" when the fence names none,
        // and the code trimmed.
        VBox box = CodeBlockView.create();
        CodeBlockView.update(box, lang == null || lang.isEmpty() ? "text" : lang, code.strip());
        return box;
    }
}
