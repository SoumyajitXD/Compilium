package com.soumyajit.compilium.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Preserve the exact input before Forge can correct or remove unknown keys. */
public final class ConfigBackup {
    private ConfigBackup() { }

    public static void preserve(Path config) throws IOException {
        if (!Files.exists(config)) return;
        byte[] original = Files.readAllBytes(config);
        final String digest;
        try {
            digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        Path backup = config.resolveSibling(config.getFileName() + ".pre-forge-" + digest + ".bak");
        if (Files.exists(backup)) {
            if (!java.util.Arrays.equals(original, Files.readAllBytes(backup)))
                throw new IOException("Existing configuration backup does not match input");
            return;
        }
        Path tmp = Files.createTempFile(config.getParent(), "compilium-config-backup-", ".tmp");
        try {
            Files.write(tmp, original);
            try {
                Files.move(tmp, backup, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(tmp, backup);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
