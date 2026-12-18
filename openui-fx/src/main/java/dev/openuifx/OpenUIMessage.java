package dev.openuifx;

import com.openui.lang.OpenUIValue;
import java.net.*;
import java.util.*;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * A stored assistant message in the OpenUI envelope: the program, optional context and
 * attributes, framed by {@code ]]>openui:} marker lines.
 *
 * <pre>{@code
 * OpenUIMessage message = OpenUIMessage.parse(stored, false);
 * view.setText(message.content());
 * }</pre>
 *
 * @param content    the program text
 * @param context    JSON context, a raw string if it was not JSON, or {@code null}
 * @param attributes attributes from the content marker line, in order
 * @param end        {@code true} if the message carried an end marker
 */
public record OpenUIMessage(String content, OpenUIValue context, Map<String, String> attributes, boolean end) {
    private static final String PREFIX = "]]>openui:";
    private static final Pattern MARKER = Pattern.compile("]]>openui:([a-z]+)(?:\\?(.*))?");
    // As lang-core's RETRY_CUT: a mid-line `]]>openui:con` at the end of a stream may become a
    // content line. A lone `]` or `]]` is not held: it closes an array far more often than it
    // starts a marker, and holding it would cut JSON payloads and differ from the reference.
    private static final Pattern CUT = Pattern.compile("[^\\n](]]>[a-z:]*)$");

    /**
     * Creates a message. The attributes are copied.
     *
     * @param content    the program text
     * @param context    context value, or {@code null}
     * @param attributes attributes to encode
     * @param end        whether to write an end marker
     */
    public OpenUIMessage {
        attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    /**
     * Creates a message from plain Java data, so Java code needs no Kotlin {@code Companion} call.
     *
     * <pre>{@code
     * String stored = OpenUIMessage.of(program, Map.of("formState", form), Map.of(), true).encode();
     * }</pre>
     *
     * @param content    the program text
     * @param context    a {@code String}, {@code Number}, {@code Boolean}, {@code Map} or {@code List},
     *                   nested as JSON allows, or {@code null} for none
     * @param attributes attributes to encode
     * @param end        whether to write an end marker
     * @return the message
     */
    public static OpenUIMessage of(String content, Object context, Map<String, String> attributes, boolean end) {
        return new OpenUIMessage(content, context == null ? null : OpenUIValues.of(context), attributes, end);
    }

    /**
     * Returns the context as plain Java data, as {@link OpenUIValues#toJava} converts it.
     *
     * @return a {@code String}, {@code Double}, {@code Boolean}, an unmodifiable {@code List} or
     *         {@code Map}, or {@code null} when there is no context
     */
    public Object contextData() { return OpenUIValues.toJava(context); }

    /**
     * Writes the message with form-encoded attributes.
     *
     * @return the envelope text
     */
    public String encode() {
        var query = new StringJoiner("&", "?", "").setEmptyValue("");
        attributes.forEach((k,v) -> query.add(URLEncoder.encode(k, UTF_8) + "=" + URLEncoder.encode(v, UTF_8)));
        String out = PREFIX + "content" + query + "\n" + content;
        if (context != null && !context.isNull()) out += "\n" + PREFIX + "context\n" + contextText(context);
        return end ? out + "\n" + PREFIX + "end" : out;
    }

    /**
     * As lang-core's buildMessage, a string is written as is and any other value as JSON, so raw
     * text {@link #parse} could not read as JSON comes back unchanged. A string that would read
     * back as JSON, such as {@code "123"}, {@code "true"} or {@code "{}"}, is written as a JSON
     * string instead, so it reads back as the same string. lang-core writes those unquoted.
     */
    private static String contextText(OpenUIValue context) {
        String text = context.stringOrNull();
        if (text == null) return context.toJson();
        try {
            OpenUIValue.Companion.fromJson(text);
            return context.toJson();
        } catch (Exception raw) {
            return text;
        }
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, UTF_8); }
        catch (IllegalArgumentException e) { return s; }
    }

    /**
     * Decodes the latest attempt in a stored or streaming message. While streaming, a marker
     * line that may still be incomplete is held back.
     *
     * @param raw       the whole message so far
     * @param streaming {@code true} if more text may follow
     * @return the decoded message; plain text without markers becomes its content
     */
    public static OpenUIMessage parse(String raw, boolean streaming) {
        if (!raw.contains("]]>")) {
            int newline = raw.lastIndexOf('\n');
            String last = raw.substring(newline + 1);
            boolean held = streaming && !last.isEmpty() && PREFIX.startsWith(last);
            String content = held ? raw.substring(0, Math.max(0, newline)).replaceFirst("\\r$", "") : raw;
            return new OpenUIMessage(content, null, Map.of(), false);
        }
        String text = raw.replaceAll("([^\\n])(?=]]>openui:content(?:\\?|\\r?\\n|$))", "$1\n");
        var cut = CUT.matcher(text);
        if (streaming && cut.find() && (PREFIX + "content").startsWith(cut.group(1)))
            text = text.substring(0, cut.start(1));
        String[] lines = text.split("\n", -1);
        String last = lines[lines.length - 1];
        boolean held = streaming && !last.isEmpty() && (last.startsWith(PREFIX) || PREFIX.startsWith(last));
        int size = lines.length - (held ? 1 : 0);
        var attrs = new LinkedHashMap<String, String>();
        List<String> body = new ArrayList<>(), content = body, context = null;
        boolean end = false;
        for (int i = 0; i < size; i++) {
            var marker = MARKER.matcher(lines[i].replaceFirst("\\r$", ""));
            if (!marker.matches()) {
                body.add(lines[i]);
                continue;
            }
            close(body);
            if ("end".equals(marker.group(1))) {
                end = true;
                if (i == size - 2 && lines[i + 1].isEmpty()) break;
                continue;
            }
            body = new ArrayList<>();
            if ("context".equals(marker.group(1))) context = body;
            if ("content".equals(marker.group(1))) {
                content = body;
                context = null;
                end = false;
                attrs.clear();
                for (String pair : Objects.toString(marker.group(2), "").split("&")) {
                    var kv = pair.split("=", 2);
                    if (!kv[0].isEmpty()) attrs.put(decode(kv[0]), kv.length == 1 ? "" : decode(kv[1]));
                }
            }
        }
        if (held) close(body);
        OpenUIValue data = null;
        if (context != null) {
            String json = String.join("\n", context);
            try { data = OpenUIValue.Companion.fromJson(json); }
            catch (Exception ex) { data = OpenUIValue.Companion.of(json); }
        }
        return new OpenUIMessage(String.join("\n", content), data, attrs, end);
    }

    private static void close(List<String> lines) {
        int i = lines.size() - 1;
        if (i >= 0) lines.set(i, lines.get(i).replaceFirst("\\r$", ""));
    }
}
