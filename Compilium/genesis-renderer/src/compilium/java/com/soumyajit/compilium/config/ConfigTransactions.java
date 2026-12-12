package com.soumyajit.compilium.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Authoritative persist-before-publish transaction engine for Compilium configuration.
 * The lock coordinates this instance only; external editors are detected before
 * writes, but this is not an inter-process compare-and-swap.
 */
public final class ConfigTransactions {
    public record Snapshot(int schema, Map<String, String> values) {
        public Snapshot {
            if (schema < 0) throw new IllegalArgumentException("negative schema");
            values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
            values.forEach((k, v) -> { Objects.requireNonNull(k); Objects.requireNonNull(v); });
        }
    }
    @FunctionalInterface public interface Validator { void validate(Snapshot value); }
    @FunctionalInterface public interface Publisher { void publish(Snapshot value) throws Exception; }
    public interface Store {
        Snapshot read() throws IOException;
        void write(Snapshot value) throws IOException;
    }
    public static final class ConflictException extends Exception {
        public ConflictException() { super("Configuration changed since editing began"); }
    }
    public static final class ApplyException extends Exception {
        private final boolean recoveryRequired;
        ApplyException(String message, Throwable cause, boolean recoveryRequired) {
            super(message, cause); this.recoveryRequired = recoveryRequired;
        }
        public boolean recoveryRequired() { return recoveryRequired; }
    }
    private final Store store;
    private final Validator validator;
    private final Publisher publisher;
    private Snapshot current;
    private long revision;
    private boolean recoveryRequired;

    public ConfigTransactions(Store store, Validator validator, Publisher publisher) throws IOException {
        this.store = Objects.requireNonNull(store);
        this.validator = Objects.requireNonNull(validator);
        this.publisher = Objects.requireNonNull(publisher);
        current = store.read();
        validator.validate(current);
    }
    public synchronized Snapshot current() { return current; }
    public synchronized boolean recoveryRequired() { return recoveryRequired; }
    public synchronized Session edit() {
        if (recoveryRequired) throw new IllegalStateException("Recovery required");
        return new Session(revision, current);
    }
    public final class Session {
        private final long baseRevision;
        private final Snapshot base;
        private final Map<String, String> staged;
        private boolean closed;
        private Session(long revision, Snapshot base) {
            this.baseRevision = revision; this.base = base; staged = new LinkedHashMap<>(base.values());
        }
        private void checkOpen() { if (closed) throw new IllegalStateException("Session closed"); }
        public synchronized void set(String key, String value) { checkOpen(); staged.put(Objects.requireNonNull(key), Objects.requireNonNull(value)); }
        public synchronized void reset() { checkOpen(); staged.clear(); staged.putAll(base.values()); }
        public synchronized void defaults(Map<String, String> values) { checkOpen(); staged.clear(); staged.putAll(values); }
        public synchronized Snapshot staged() { checkOpen(); return new Snapshot(base.schema(), staged); }
        public synchronized boolean dirty() { return !staged().equals(base); }
        public synchronized void cancel() { checkOpen(); closed = true; }
        public synchronized void apply() throws IOException, ConflictException, ApplyException {
            checkOpen();
            Snapshot next = staged();
            synchronized (ConfigTransactions.this) {
                if (recoveryRequired) throw new IllegalStateException("Recovery required");
                if (revision != baseRevision || !store.read().equals(base)) throw new ConflictException();
                validator.validate(next);
                if (next.equals(base)) { closed = true; return; }
                // A custom store may mutate before throwing; lock edits if its state is
                // changed or cannot be inspected, rather than silently diverging.
                try {
                    store.write(next);
                } catch (IOException | RuntimeException failure) {
                    try { recoveryRequired = !store.read().equals(base); }
                    catch (Exception inspection) { failure.addSuppressed(inspection); recoveryRequired = true; }
                    throw failure;
                }
                try {
                    publisher.publish(next);
                } catch (Exception failure) {
                    boolean incomplete = false;
                    try { store.write(base); } catch (Exception rollback) { failure.addSuppressed(rollback); incomplete = true; }
                    try { publisher.publish(base); } catch (Exception rollback) { failure.addSuppressed(rollback); incomplete = true; }
                    recoveryRequired = incomplete;
                    throw new ApplyException("Runtime publication failed; rollback " + (incomplete ? "incomplete" : "attempted"), failure, incomplete);
                }
                current = next;
                revision++;
                closed = true;
            }
        }
    }

    /** Atomic replacement is required; unsupported file systems fail closed. Backup is explicit. */
    public static final class AtomicFileStore implements Store {
        private static final String MAGIC = "COMPILIUM-CONFIG-1";
        private final Path path;
        private final Path backup;
        public AtomicFileStore(Path path) {
            this.path = path.toAbsolutePath();
            this.backup = this.path.resolveSibling(this.path.getFileName() + ".bak");
        }
        public Snapshot read() throws IOException { return decode(Files.readString(path, StandardCharsets.UTF_8)); }
        public void write(Snapshot value) throws IOException {
            byte[] bytes = encode(value).getBytes(StandardCharsets.UTF_8);
            if (Files.exists(path)) {
                // Never overwrite the last backup with corrupt input.
                read();
                replace(backup, Files.readAllBytes(path));
            }
            replace(path, bytes);
        }
        public void recoverBackup() throws IOException {
            byte[] data = Files.readAllBytes(backup);
            decode(new String(data, StandardCharsets.UTF_8));
            replace(path, data);
        }
        public Snapshot readBackup() throws IOException {
            return decode(Files.readString(backup, StandardCharsets.UTF_8));
        }
        private static void replace(Path destination, byte[] bytes) throws IOException {
            Path parent = destination.getParent();
            Path tmp = Files.createTempFile(parent, ".compilium-", ".tmp");
            try {
                try (var channel = java.nio.channels.FileChannel.open(tmp, java.nio.file.StandardOpenOption.WRITE)) {
                    var buffer = java.nio.ByteBuffer.wrap(bytes);
                    while (buffer.hasRemaining()) channel.write(buffer);
                    channel.force(true);
                }
                try { Files.move(tmp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                catch (AtomicMoveNotSupportedException unsupported) { throw new IOException("Atomic replacement unavailable", unsupported); }
            } finally { Files.deleteIfExists(tmp); }
        }
        private static String encode(Snapshot value) {
            var out = new StringBuilder(MAGIC).append('\n').append(value.schema()).append('\n');
            var encoder = Base64.getUrlEncoder().withoutPadding();
            new TreeMap<>(value.values()).forEach((key, entry) -> out
                    .append(encoder.encodeToString(key.getBytes(StandardCharsets.UTF_8))).append('=')
                    .append(encoder.encodeToString(entry.getBytes(StandardCharsets.UTF_8))).append('\n'));
            return out.toString();
        }
        private static Snapshot decode(String text) throws IOException {
            String[] lines = text.split("\\n", -1);
            if (lines.length < 3 || !MAGIC.equals(lines[0]) || !lines[lines.length - 1].isEmpty()) throw new IOException("Invalid configuration header or truncation");
            try {
                int schema = Integer.parseInt(lines[1]);
                var values = new LinkedHashMap<String, String>();
                var decoder = Base64.getUrlDecoder();
                for (int i = 2; i < lines.length - 1; i++) {
                    int split = lines[i].indexOf('=');
                    if (split < 0) throw new IllegalArgumentException("missing separator");
                    String key = new String(decoder.decode(lines[i].substring(0, split)), StandardCharsets.UTF_8);
                    String val = new String(decoder.decode(lines[i].substring(split + 1)), StandardCharsets.UTF_8);
                    if (values.putIfAbsent(key, val) != null) throw new IllegalArgumentException("duplicate key");
                }
                return new Snapshot(schema, values);
            } catch (IllegalArgumentException bad) { throw new IOException("Corrupt configuration", bad); }
        }
    }
}
