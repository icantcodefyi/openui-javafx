package dev.openuifx.examples;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Each heading lists the components shown together in a runnable example. */
final class ComponentGalleryBuilder {
    private ComponentGalleryBuilder() {}

    /** One runnable example and the components it shows; the first names it. */
    record Section(List<String> names, String source) {}

    static Map<String, String> snippets() {
        var entries = new LinkedHashMap<String, String>();
        for (Section section : sections("gallery.openui")) {
            for (String name : section.names()) entries.put(name, section.source());
        }
        return entries;
    }

    /** The sections of a bundled catalog, with SAMPLE and DETAIL resolved to bundled images. */
    static List<Section> sections(String resource) {
        try (var stream = Objects.requireNonNull(Playground.class.getResourceAsStream(resource), resource)) {
            String catalog = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("SAMPLE", image("ridge")).replace("DETAIL", image("summit"));
            var sections = new ArrayList<Section>();
            for (String section : catalog.strip().split("(?m)^# ")) {
                if (section.isEmpty()) continue;
                String[] parts = section.split("\n", 2);
                sections.add(new Section(List.of(parts[0].strip().split(" ")), parts[1].strip()));
            }
            return sections;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static String image(String name) {
        return Objects.requireNonNull(Playground.class.getResource(name + ".png")).toExternalForm();
    }
}
