package dev.openuifx.examples;

import com.openui.lang.OpenUIError;
import dev.openuifx.StandardLibrary;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
    private static final Pattern ASSIGNMENT = Pattern.compile("^(\\$?[A-Za-z_]\\w*)\\s*=(?!=)");
    /** A name used as a value: not a member, builtin or call. */
    private static final Pattern REFERENCE = Pattern.compile("(?<![\\w$@.])(\\$?[A-Za-z_]\\w*)(?![\\w(]|\\s*\\()");
    private static final Pattern OBJECT_KEY = Pattern.compile("([{,]\\s*)[A-Za-z_]\\w*\\s*:");
    private static final String CONTINUES = "=+-*/%?:&|,<>.";
    private static final String CONTINUED = "+-*/%?:&|.<>=";

    private Diagnostics() {}

    /** Checks a complete program. {@code rendered} adds the errors the view found while evaluating it. */
    static List<Item> of(String source, List<OpenUIError> rendered) {
        if (source.isBlank()) return List.of();
        var meta = StandardLibrary.load().parse(source);
        var lines = source.split("\n", -1);
        var code = Source.scan(lines);
        var found = new LinkedHashSet<Item>();
        var errors = new ArrayList<>(meta.getMeta().getErrors());
        errors.addAll(rendered);
        for (var error : errors) {
            found.add(new Item(code.definition(error.getStatementId()), describe(error)));
        }
        for (String name : meta.getMeta().getUnresolved()) {
            found.add(unresolved(lines, code, name));
        }
        for (String name : meta.getMeta().getOrphaned()) {
            found.add(new Item(code.definition(name), "`" + name + "` is never used, so it does not render"));
        }
        // Text with no statement at all is covered by the missing root below.
        if (!code.definitions().isEmpty()) {
            for (int line : code.strays()) {
                if (found.stream().noneMatch(item -> item.line() == line)) {
                    found.add(new Item(line, "Not a statement, so it is ignored. Expected: name = expression"));
                }
            }
        }
        if (meta.getMeta().getIncomplete()) {
            found.add(new Item(lastLine(lines), "Source ends inside a statement. Check quotes and brackets"));
        }
        if (!meta.getHasRoot() && found.stream().noneMatch(item -> item.message().startsWith("No root"))) {
            found.add(new Item(0, "No root statement. Start with: root = Stack([...])"));
        }
        return found.stream().sorted(Comparator.comparingInt(Item::line)).toList();
    }

    private static Item unresolved(String[] lines, Source code, String name) {
        int defined = code.definition(name);
        if (defined == 0) {
            return new Item(reference(lines, name), "`" + name + "` is used but never defined");
        }
        List<String> cycle = code.cycle(name);
        String reason = cycle.isEmpty() ? "" : ": reference cycle " + String.join(" → ", cycle);
        return new Item(defined, "`" + name + "` couldn't be resolved" + reason
                + ". It is defined on line " + defined);
    }

    /** The statements of a source, read line by line. */
    private record Source(Map<String, Integer> definitions, Map<String, StringBuilder> bodies, List<Integer> strays) {

        static Source scan(String[] lines) {
            var source = new Source(new HashMap<>(), new HashMap<>(), new ArrayList<>());
            boolean fenced = Arrays.stream(lines).anyMatch(line -> line.strip().startsWith("```"));
            boolean inside = !fenced;
            var open = new Scanner();
            boolean trailing = false;
            StringBuilder body = null;
            for (int i = 0; i < lines.length; i++) {
                if (fenced && lines[i].strip().startsWith("```") && open.quote == 0) {
                    inside = !inside;
                    open = new Scanner();
                    trailing = false;
                    body = null;
                    continue;
                }
                if (!inside) continue;
                boolean continuation = open.quote != 0 || open.depth > 0 || trailing;
                var next = new Scanner(open);
                String text = next.clean(lines[i]).strip();
                var assignment = ASSIGNMENT.matcher(text);
                if (!continuation && text.isEmpty()) continue;
                if (!continuation && assignment.find()) {
                    String name = assignment.group(1);
                    source.definitions.put(name, i + 1);
                    body = new StringBuilder(text.substring(assignment.end()));
                    source.bodies.put(name, body);
                } else if (continuation || body != null && CONTINUED.indexOf(text.charAt(0)) >= 0) {
                    if (body != null) body.append(' ').append(text);
                } else {
                    // A stray line must not open a string or bracket that swallows the next one.
                    source.strays.add(i + 1);
                    body = null;
                    continue;
                }
                open = next;
                if (!text.isEmpty()) trailing = CONTINUES.indexOf(text.charAt(text.length() - 1)) >= 0;
            }
            return source;
        }

        int definition(String name) {
            return name == null ? 0 : definitions.getOrDefault(name, 0);
        }

        /** The shortest path of references from {@code name} back to itself, or empty. */
        List<String> cycle(String name) {
            var from = new HashMap<String, String>();
            var queue = new ArrayDeque<>(List.of(name));
            while (!queue.isEmpty()) {
                String current = queue.remove();
                var body = bodies.get(current);
                if (body == null) continue;
                var uses = REFERENCE.matcher(OBJECT_KEY.matcher(body).replaceAll("$1"));
                while (uses.find()) {
                    String used = uses.group(1);
                    if (used.equals(name)) {
                        var path = new ArrayList<>(List.of(name));
                        for (String step = current; step != null; step = from.get(step)) path.add(0, step);
                        return path;
                    }
                    if (bodies.containsKey(used) && from.putIfAbsent(used, current) == null) queue.add(used);
                }
            }
            return List.of();
        }
    }

    /** Blanks strings and comments while counting the brackets a statement holds open. */
    private static final class Scanner {
        char quote;
        int depth;

        Scanner() {}

        Scanner(Scanner from) {
            quote = from.quote;
            depth = from.depth;
        }

        String clean(String line) {
            var out = new StringBuilder();
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (quote != 0) {
                    if (c == '\\') i++;
                    else if (c == quote) {
                        out.append(c);
                        quote = 0;
                    }
                    continue;
                }
                if (c == '#' || c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') break;
                if (c == '"' || c == '\'') quote = c;
                else if (c == '(' || c == '[' || c == '{') depth++;
                else if (c == ')' || c == ']' || c == '}') depth = Math.max(0, depth - 1);
                out.append(c);
            }
            return out.toString();
        }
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
