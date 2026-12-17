package dev.openuifx.examples;

import com.openui.lang.OpenUIError;
import dev.openuifx.StandardLibrary;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/** Turns parser and renderer findings into messages that point at a source line. */
final class Diagnostics {
    /** A finding. {@code line} counts from 1, and 0 means the finding belongs to no single line. */
    record Item(int line, String message) {
        @Override public String toString() {
            return (line > 0 ? "L%02d  ".formatted(line) : "—    ") + message;
        }
    }

    private static final Pattern STRING = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*+\"?");

    private Diagnostics() {}

    /** Checks a complete program. {@code rendered} adds the errors the view found while evaluating it. */
    static List<Item> of(String source, List<OpenUIError> rendered) {
        if (source.isBlank()) return List.of();
        var meta = StandardLibrary.load().parse(source);
        var lines = source.split("\n", -1);
        var found = new LinkedHashSet<Item>();
        var errors = new ArrayList<>(meta.getMeta().getErrors());
        errors.addAll(rendered);
        for (var error : errors) {
            found.add(new Item(definition(lines, error.getStatementId()), describe(error)));
        }
        for (String name : meta.getMeta().getUnresolved()) {
            found.add(new Item(reference(lines, name), "`" + name + "` is used but never defined"));
        }
        for (String name : meta.getMeta().getOrphaned()) {
            found.add(new Item(definition(lines, name), "`" + name + "` is never used, so it does not render"));
        }
        if (meta.getMeta().getIncomplete()) {
            found.add(new Item(lastLine(lines), "Source ends inside a statement. Check quotes and brackets"));
        }
        if (!meta.getHasRoot() && found.stream().noneMatch(item -> item.message().startsWith("No root"))) {
            found.add(new Item(0, "No root statement. Start with: root = Stack([...])"));
        }
        return found.stream().sorted(Comparator.comparingInt(Item::line)).toList();
    }

    private static String describe(OpenUIError error) {
        String message = error.getMessage();
        // The parser appends the whole catalog or signature. Keep the finding itself.
        int cut = message.indexOf(" Available components:");
        if (cut < 0) cut = message.indexOf(" — signature:");
        if (cut >= 0) message = message.substring(0, cut);
        return error.getComponent() == null || message.contains(error.getComponent())
                ? message : error.getComponent() + ": " + message;
    }

    /** The last line that assigns {@code name}, since a later statement replaces an earlier one. */
    private static int definition(String[] lines, String name) {
        if (name == null || name.isEmpty()) return 0;
        var assignment = Pattern.compile("^\\s*" + Pattern.quote(name) + "\\s*=(?!=)");
        for (int i = lines.length - 1; i >= 0; i--)
            if (assignment.matcher(lines[i]).find()) return i + 1;
        return 0;
    }

    private static int reference(String[] lines, String name) {
        var use = Pattern.compile("(?<![\\w$@.])" + Pattern.quote(name) + "(?![\\w])");
        for (int i = 0; i < lines.length; i++)
            if (use.matcher(STRING.matcher(lines[i]).replaceAll("\"\"")).find()) return i + 1;
        return 0;
    }

    private static int lastLine(String[] lines) {
        for (int i = lines.length - 1; i >= 0; i--)
            if (!lines[i].isBlank() && !lines[i].startsWith("```")) return i + 1;
        return 0;
    }
}
