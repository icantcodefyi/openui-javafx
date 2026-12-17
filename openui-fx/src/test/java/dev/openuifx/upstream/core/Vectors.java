package dev.openuifx.upstream.core;

import com.openui.lang.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Inputs and full outputs captured from the pinned lang-core tests, including table rows. */
final class Vectors {
    static OpenUIObject read(String name) {
        try (var in = Vectors.class.getResourceAsStream(name + ".json")) {
            return (OpenUIObject) OpenUIValue.Companion.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    static List<OpenUIObject> rows(OpenUIObject data, String key) {
        return ((OpenUIArray) data.get(key)).getItems().stream().map(OpenUIObject.class::cast).toList();
    }

    static String str(OpenUIObject row, String key) {
        return row.get(key) == null ? null : row.get(key).stringOrNull();
    }

    static OpenUIObject json(String s) {
        return (OpenUIObject) OpenUIValue.Companion.fromJson(s.replace('\'', '"'));
    }

    static OpenUIObject get(OpenUIObject o, String... keys) {
        for (String k : keys) o = (OpenUIObject) o.get(k);
        return o;
    }

    static void fails(String message, Runnable operation) {
        var error = assertThrows(IllegalArgumentException.class, operation::run);
        assertTrue(error.getMessage().contains(message), error.getMessage());
    }
}
