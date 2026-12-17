package dev.openuifx;

import com.openui.lang.*;
import java.util.*;
import java.util.regex.Pattern;

/** Program and script metadata from a response. Decoding never runs script code. */
public record ResponseBundle(String program, Set<String> scripts, boolean complete, boolean isBundle,
                             String error, String scriptRevision) {
    private static final String SCRIPTS = "]]>openui:scripts";
    private static final Pattern CONTENT = Pattern.compile("(?m)^]]>openui:content(?:\\?.*)?\\r?$(\\n?)");

    /** Reads plain source, a framed response or a legacy scripts bundle. Pass the entire prefix when streaming. */
    public static ResponseBundle parse(String response, boolean streaming) {
        String text = Objects.toString(response, "");
        var line = CONTENT.matcher(text);
        boolean framed = line.find() && (!streaming || !line.group(1).isEmpty());
        var message = OpenUIMessage.parse(text.replaceAll("(?m)^]]>openui:scripts(?=\\?|\\r?$)", "$0 "), streaming);
        String program = message.content();
        int at = marker(program, 0);
        boolean section = at >= 0 && program.startsWith(SCRIPTS, at);
        Map<String, String> scripts = null;
        if (section) {
            int newline = program.indexOf('\n', at);
            int to = program.length();
            if (newline >= 0) {
                int next = marker(program, newline + 1);
                if (next >= 0) to = next;
                scripts = read(program.substring(at + SCRIPTS.length(), newline), program.substring(newline + 1, to));
            }
            program = program.substring(0, at).replaceFirst("\\r?\\n$", "")
                    + (to == program.length() ? "" : "\n" + program.substring(to));
        }
        boolean valid = !section || scripts != null;
        String revision = null;
        if (scripts != null && !scripts.isEmpty()) {
            var entries = new StringJoiner(",", "[", "]");
            scripts.forEach((name, code) -> entries.add("{\"name\":" + OpenUIValue.Companion.of(name).toJson()
                    + ",\"code\":" + OpenUIValue.Companion.of(code).toJson() + "}"));
            revision = entries.toString();
        }
        return new ResponseBundle(program, scripts == null ? Set.of() : Set.copyOf(scripts.keySet()),
                valid && (!streaming || !framed || message.end()), framed || section || message.end(),
                valid || streaming ? null : "Invalid scripts bundle", revision);
    }

    private static Map<String, String> read(String header, String payload) {
        try {
            if (!(OpenUIValue.Companion.fromJson(header) instanceof OpenUIObject h)
                    || !(OpenUIValue.Companion.fromJson(payload) instanceof OpenUIArray a)
                    || !OpenUIValue.Companion.of(a.getSize()).equals(h.get("count"))) return null;
            var scripts = new TreeMap<String, String>();
            for (var item : a.getItems()) {
                if (!(item instanceof OpenUIObject s) || s.get("name") == null || s.get("code") == null) return null;
                String name = s.get("name").stringOrNull(), code = s.get("code").stringOrNull();
                if (name == null || name.isEmpty() || code == null || scripts.put(name, code) != null) return null;
            }
            return scripts;
        } catch (Exception invalid) { return null; }
    }

    private static int marker(String text, int start) {
        char quote = 0;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if (c == '#' || text.startsWith("//", i)) {
                i = text.indexOf('\n', i);
                if (i < 0) return -1;
            } else if (c == '"' || c == '\'') quote = c;
            else if (text.startsWith("]]>", i)) return i;
        }
        return -1;
    }
}
