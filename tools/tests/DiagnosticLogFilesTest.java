package vn.antcontainer;

import java.io.*;
import java.nio.file.*;

public class DiagnosticLogFilesTest {
    static int checks;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("ant-diagnostic-clear-test-");
        try {
            check(DiagnosticLogFiles.cutoff(root.toFile()) == 0);
            String[] logs = {"controller.log", "engine.log", "authenticator.log", "google-ui.log", "process-123.log"};
            for (String name : logs) Files.writeString(root.resolve(name), "old diagnostic");
            Files.writeString(root.resolve("accounts.json"), "keep account data");
            Files.writeString(root.resolve("process-other.log"), "unrelated");
            Files.createDirectory(root.resolve("regions"));
            Files.writeString(root.resolve("regions/save.dat"), "keep game data");
            DiagnosticLogFiles.clear(root.toFile(), 123456789L);
            for (String name : logs) check(!Files.exists(root.resolve(name)));
            check(DiagnosticLogFiles.cutoff(root.toFile()) == 123456789L);
            check(Files.readString(root.resolve("accounts.json")).equals("keep account data"));
            check(Files.readString(root.resolve("regions/save.dat")).equals("keep game data"));
            check(Files.exists(root.resolve("process-other.log")));
            Files.writeString(root.resolve("controller.log"), "new diagnostic");
            check(Files.readString(root.resolve("controller.log")).equals("new diagnostic"));
            DiagnosticLogFiles.clear(root.toFile(), 123456999L);
            check(DiagnosticLogFiles.cutoff(root.toFile()) == 123456999L);
            check(!Files.exists(root.resolve("controller.log")));
            System.out.println("PASS: " + checks + " diagnostic file clearing checks");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }
}
