package dev.openuifx.adapter;

import com.openui.lang.Library;
import dev.openuifx.StandardLibrary;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

record StreamingCases(String name, String source, Library library) {
    static List<StreamingCases> all() throws IOException {
        var programs = new ArrayList<StreamingCases>();
        for (Path dir : Fixtures.folders().toList()) {
            if (Files.exists(dir.resolve("validation.json"))) continue;
            String name = Fixtures.ROOT.relativize(dir).toString().replace('\\', '/');
            programs.add(new StreamingCases(name, Fixtures.source(dir), Fixtures.LIBRARY));
        }
        assertEquals(58, programs.size());
        for (Path demo : StreamingTortureTest.demoFiles())
            programs.add(new StreamingCases(demo.getFileName().toString(), Files.readString(demo), StandardLibrary.load()));
        return programs;
    }

    static void report(String name, Map<String, ?> counts) throws IOException {
        var reports = Path.of(System.getProperty("streamReports", "build/reports"));
        Files.createDirectories(reports);
        Files.writeString(reports.resolve(name + ".json"), Values.of(counts).toJson() + "\n");
    }
}
