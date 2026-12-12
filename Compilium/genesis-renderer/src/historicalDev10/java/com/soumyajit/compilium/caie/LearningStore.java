package com.soumyajit.compilium.caie;

import java.io.*;
import java.nio.file.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.zip.CRC32;

/** Small local model. Fingerprints must contain only non-identifying capability/configuration buckets. */
public final class LearningStore {
    private static final int MAGIC = 0x43414945;
    private static final int VERSION_1 = 1;
    private static final int VERSION_2 = 2;
    public static final int VERSION = 3;
    public static final int DEFAULT_MODEL_VERSION = 1;
    private static final int MAX_BYTES = 32768;
    private static final int MAX_ENTRIES = 128;

    private LearningStore() { }

    /** Writes a complete v3 snapshot beside the target, then replaces it. Call off the render thread. */
    public static void save(Path path, String fingerprint, Map<String, AdaptiveController.Estimate> data) throws IOException {
        save(path, fingerprint, data, DEFAULT_MODEL_VERSION);
    }

    /** Writes a complete v3 snapshot with an explicit {@code modelVersion} header. Call off the render thread. */
    public static void save(Path path, String fingerprint, Map<String, AdaptiveController.Estimate> data, int modelVersion) throws IOException {
        Objects.requireNonNull(path);
        validateFingerprint(fingerprint);
        Objects.requireNonNull(data);
        if (modelVersion < 0) throw new IllegalArgumentException("invalid modelVersion");
        if (data.size() > MAX_ENTRIES) throw new IllegalArgumentException("too many entries");
        long nowMillis = System.currentTimeMillis();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeUTF(fingerprint);
            out.writeInt(modelVersion);
            out.writeInt(data.size());
            for (var e : data.entrySet()) {
                if (e.getKey() == null || !e.getKey().matches("[A-Za-z0-9_.-]{1,64}:[A-Za-z0-9_.-]{1,64}")) {
                    throw new IllegalArgumentException("invalid key");
                }
                var value = Objects.requireNonNull(e.getValue());
                out.writeUTF(e.getKey());
                out.writeInt(value.count());
                out.writeDouble(value.mean());
                out.writeDouble(value.m2());
                out.writeLong(nowMillis);
                out.writeDouble(Math.min(1.0, value.count() / 8.0));
            }
        }
        CRC32 checksum = new CRC32();
        checksum.update(bytes.toByteArray());
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeLong(checksum.getValue());
        }
        if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("model too large");
        Path target = path.toAbsolutePath();
        Path parent = target.getParent();
        Files.createDirectories(parent);
        Path temp = Files.createTempFile(parent, "compilium-learning-", ".tmp");
        try {
            Files.write(temp, bytes.toByteArray(), StandardOpenOption.TRUNCATE_EXISTING);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Loads v1, v2, or v3 snapshots. Corruption, unknown versions, and changed fingerprints fail closed to empty learning.
     */
    public static Map<String, AdaptiveController.Estimate> load(Path path, String fingerprint) throws IOException {
        return load(path, fingerprint, DEFAULT_MODEL_VERSION);
    }

    /**
     * Loads v1, v2, or v3 snapshots, validating {@code expectedModelVersion} for v3 snapshots when positive.
     * V1 and v2 snapshots are migrated cleanly.
     */
    public static Map<String, AdaptiveController.Estimate> load(Path path, String fingerprint, int expectedModelVersion) throws IOException {
        validateFingerprint(fingerprint);
        if (!Files.isRegularFile(path) || Files.size(path) > MAX_BYTES) return Map.of();
        byte[] contents;
        try (InputStream input = Files.newInputStream(path)) {
            contents = input.readNBytes(MAX_BYTES + 1);
        }
        if (contents.length < 8 || contents.length > MAX_BYTES) return Map.of();
        CRC32 checksum = new CRC32();
        checksum.update(contents, 0, contents.length - 8);
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(contents))) {
            int magic = in.readInt();
            int version = in.readInt();
            if (magic != MAGIC || (version != VERSION_1 && version != VERSION_2 && version != VERSION)
                    || !in.readUTF().equals(fingerprint)) {
                return Map.of();
            }
            if (version == VERSION) {
                int modelVersion = in.readInt();
                if (modelVersion < 0 || (expectedModelVersion > 0 && modelVersion != expectedModelVersion)) {
                    return Map.of();
                }
            }
            int size = in.readInt();
            if (size < 0 || size > MAX_ENTRIES) return Map.of();
            Map<String, AdaptiveController.Estimate> result = new LinkedHashMap<>();
            for (int i = 0; i < size; i++) {
                String key = in.readUTF();
                if (!key.matches("[A-Za-z0-9_.-]{1,64}:[A-Za-z0-9_.-]{1,64}")) return Map.of();
                int count = in.readInt();
                double mean = in.readDouble();
                double m2 = in.readDouble();
                if (version == VERSION_2 || version == VERSION) {
                    long updatedAt = in.readLong();
                    double confidence = in.readDouble();
                    if (updatedAt < 0 || !Double.isFinite(confidence) || confidence < 0.0 || confidence > 1.0) {
                        return Map.of();
                    }
                }
                var value = new AdaptiveController.Estimate(count, mean, m2);
                if (result.put(key, value) != null) return Map.of();
            }
            if (in.readLong() != checksum.getValue() || in.read() != -1) return Map.of();
            return Map.copyOf(result);
        } catch (EOFException | UTFDataFormatException | IllegalArgumentException e) {
            return Map.of();
        }
    }

    private static void validateFingerprint(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_.-]{1,128}")) {
            throw new IllegalArgumentException("invalid fingerprint");
        }
    }
}
