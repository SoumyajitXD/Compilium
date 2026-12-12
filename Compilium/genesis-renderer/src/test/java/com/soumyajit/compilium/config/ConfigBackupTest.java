package com.soumyajit.compilium.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class ConfigBackupTest {
    @TempDir Path directory;

    @Test void preservesExactMalformedAndUnknownDataAndDeduplicates() throws Exception {
        Path file = directory.resolve("compilium-client.toml");
        ConfigBackup.preserve(file);
        String original = "[legacy]\nunknown = [broken\n";
        Files.writeString(file, original);
        ConfigBackup.preserve(file);
        ConfigBackup.preserve(file);
        try (var paths = Files.list(directory)) {
            var backups = paths.filter(p -> p.toString().endsWith(".bak")).toList();
            assertEquals(1, backups.size());
            assertEquals(original, Files.readString(backups.get(0)));
        }
        Files.writeString(file, "changed");
        ConfigBackup.preserve(file);
        try (var paths = Files.list(directory)) {
            assertEquals(2, paths.filter(p -> p.toString().endsWith(".bak")).count());
        }
    }
    @Test void refusesAConflictingBackupWithoutChangingTheSource() throws Exception {
        Path file = directory.resolve("compilium-client.toml");
        Files.writeString(file, "legacy = true");
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(file)));
        Files.writeString(directory.resolve("compilium-client.toml.pre-forge-" + hash + ".bak"), "wrong");
        assertThrows(java.io.IOException.class, () -> ConfigBackup.preserve(file));
        assertEquals("legacy = true", Files.readString(file));
    }

}
