package com.soumyajit.compilium.config;

import com.soumyajit.compilium.compatibility.FeatureCompatibilityRegistry;
import com.soumyajit.compilium.compatibility.ModCompatibility;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Single authoritative configuration service for all Compilium-owned settings.
 * <p>
 * Backed by {@link ConfigTransactions} for persist-before-publish semantics,
 * optimistic revision/conflict detection, and atomic file replacement where supported.
 * Distinguishes desired ({@link #committed()}) from runtime-active ({@link #effective()})
 * snapshots so {@code RESTART_REQUIRED} settings never mutate live state mid-session.
 */
public final class CompiliumConfigService {
    public static final String SETTINGS_FILE_NAME = "compilium-settings.dat";
    public static final String LEGACY_TOML_FILE_NAME = "compilium-client.toml";

    @FunctionalInterface
    public interface SnapshotListener {
        void onPublished(CompiliumConfigSnapshot effective, CompiliumConfigSnapshot committed) throws Exception;
    }

    public record CommitResult(
            long revision,
            CompiliumConfigSnapshot committed,
            CompiliumConfigSnapshot effective,
            Set<String> pendingRestartKeys,
            boolean reloadRequired
    ) { }

    public record StartupReport(
            boolean migratedFromLegacy,
            boolean recoveredFromBackup,
            boolean corruptionDetected,
            String migrationSummary,
            String errorMessage
    ) { }

    private record SnapshotPair(CompiliumConfigSnapshot committed, CompiliumConfigSnapshot effective) { }

    private static volatile CompiliumConfigService globalInstance;

    private final ConfigTransactions.Store store;
    private final ConfigTransactions transactions;
    private final CopyOnWriteArrayList<SnapshotListener> listeners = new CopyOnWriteArrayList<>();
    private final StartupReport startupReport;

    private volatile SnapshotPair state;

    private CompiliumConfigService(
            ConfigTransactions.Store store,
            CompiliumConfigSnapshot initial,
            StartupReport startupReport
    ) throws IOException {
        this.store = Objects.requireNonNull(store, "store");
        Objects.requireNonNull(initial, "initial");
        this.state = new SnapshotPair(initial, initial);
        this.startupReport = Objects.requireNonNull(startupReport, "startupReport");
        this.transactions = new ConfigTransactions(
                store,
                txSnap -> CompiliumConfigSnapshot.fromTransactionSnapshot(txSnap, 0L),
                txSnap -> publishInternal(txSnap)
        );
        // Sync committedSnapshot with the store's validated snapshot at revision 0.
        CompiliumConfigSnapshot synced = CompiliumConfigSnapshot.fromTransactionSnapshot(transactions.current(), 0L);
        this.state = new SnapshotPair(synced, synced);
    }

    public static synchronized CompiliumConfigService initializeGlobal(Path configDir) {
        if (globalInstance != null) {
            return globalInstance;
        }
        try {
            globalInstance = openDirectory(configDir);
            return globalInstance;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to initialize Compilium configuration service", ex);
        }
    }

    public static CompiliumConfigService globalOrNull() {
        return globalInstance;
    }

    public static CompiliumConfigSnapshot effectiveOrDefaults() {
        CompiliumConfigService svc = globalInstance;
        return svc != null ? svc.effective() : CompiliumConfigSnapshot.defaults();
    }

    public static synchronized void resetGlobalForTesting() {
        globalInstance = null;
    }

    /** Opens or creates the authoritative store in {@code configDir}, migrating legacy TOML if needed. */
    public static CompiliumConfigService openDirectory(Path configDir) throws IOException {
        Objects.requireNonNull(configDir, "configDir");
        Files.createDirectories(configDir);
        Path settingsPath = configDir.resolve(SETTINGS_FILE_NAME);
        Path legacyTomlPath = configDir.resolve(LEGACY_TOML_FILE_NAME);
        return openFiles(settingsPath, legacyTomlPath);
    }

    public static CompiliumConfigService openFiles(Path settingsPath, Path legacyTomlPath) throws IOException {
        ConfigTransactions.AtomicFileStore fileStore = new ConfigTransactions.AtomicFileStore(settingsPath);
        boolean migrated = false;
        boolean recovered = false;
        boolean corrupt = false;
        String migrationSummary = "none";
        String errorMessage = "";

        if (!Files.exists(settingsPath)) {
            CompiliumConfigSnapshot initial = CompiliumConfigSnapshot.defaults();
            if (legacyTomlPath != null && Files.exists(legacyTomlPath)) {
                try {
                    ConfigBackup.preserve(legacyTomlPath);
                    Map<String, Object> rawToml = LegacyTomlConfigReader.readFile(legacyTomlPath);
                    ConfigMigration.MigrationResult result = ConfigMigration.migrate(rawToml);
                    Map<String, Object> known = new LinkedHashMap<>();
                    Map<String, String> unknown = new LinkedHashMap<>();
                    List<String> rejected = new ArrayList<>();
                    List<String> repairs = new ArrayList<>();
                    for (Map.Entry<String, Object> e : result.migratedConfig().entrySet()) {
                        if (CompiliumConfigSchema.isKnownKey(e.getKey())) {
                            try {
                                Object value = coerceMigratedValue(e.getKey(), e.getValue());
                                Map<String, Object> probe = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
                                probe.put("general.profile", "CUSTOM");
                                probe.put(e.getKey(), value);
                                if ("general.profile".equals(e.getKey()) && value instanceof String name) {
                                    PerformanceProfile profile = PerformanceProfile.valueOf(name.trim().toUpperCase(java.util.Locale.ROOT));
                                    if (profile.targetFps() > 0) probe.put("adaptive.targetFps", profile.targetFps());
                                }
                                CompiliumConfigSchema.validate(probe);
                                known.put(e.getKey(), value);
                            } catch (RuntimeException invalid) {
                                rejected.add(e.getKey());
                            }
                        } else if (e.getValue() != null) {
                            unknown.put(e.getKey(), String.valueOf(e.getValue()));
                        }
                    }
                    // If legacy TOML had a preset profile with a mismatched targetFps, preserve settings by switching to CUSTOM.
                    if (known.get("general.profile") instanceof String profStr
                            && known.get("adaptive.targetFps") instanceof Integer targetFps) {
                        PerformanceProfile p = PerformanceProfile.fromNameOrTarget(profStr, targetFps);
                        if (p.targetFps() > 0 && p.targetFps() != targetFps) {
                            known.put("general.profile", PerformanceProfile.CUSTOM.name());
                            repairs.add("general.profile set to CUSTOM to preserve adaptive.targetFps");
                        }
                    }
                    // Preserve the user's explicit manual cap; the adaptive minimum cannot exceed it.
                    if (Boolean.TRUE.equals(known.get("rendering.limitCosmeticParticles"))
                            && known.get("adaptive.minimumAmbientParticleBudget") instanceof Integer minimum
                            && known.get("rendering.cosmeticParticleBudget") instanceof Integer budget
                            && minimum > budget) {
                        known.put("adaptive.minimumAmbientParticleBudget", budget);
                        repairs.add("adaptive.minimumAmbientParticleBudget lowered to rendering.cosmeticParticleBudget");
                    }
                    initial = CompiliumConfigSnapshot.validated(
                            CompiliumConfigSchema.CURRENT_SCHEMA_VERSION,
                            0L,
                            known,
                            unknown
                    );
                    migrated = true;
                    migrationSummary = "Migrated v" + result.fromVersion() + " -> v" + result.toVersion()
                            + " (keys=" + result.migratedKeys().size() + ", defaults=" + result.initializedDefaults().size() + ")";
                    if (!result.migratedKeys().isEmpty()) migrationSummary += "; normalized: " + String.join(", ", result.migratedKeys());
                    if (!rejected.isEmpty()) errorMessage = "Invalid legacy settings defaulted: " + String.join(", ", rejected);
                    if (!repairs.isEmpty()) errorMessage += (errorMessage.isEmpty() ? "" : "; ") + "Legacy conflicts repaired: " + String.join(", ", repairs);
                } catch (Exception ex) {
                    errorMessage = "Legacy migration failed: " + ex.getMessage();
                    // Do not write defaults over recoverable preferences after an incomplete migration.
                    throw new IOException(errorMessage, ex);
                }
            }
            fileStore.write(initial.toTransactionSnapshot());
            return new CompiliumConfigService(
                    fileStore,
                    initial,
                    new StartupReport(migrated, false, false, migrationSummary, errorMessage)
            );
        }

        // Existing authoritative file present: read, migrate older schema if needed, or recover cleanly.
        CompiliumConfigSnapshot loaded;
        try {
            ConfigTransactions.Snapshot raw = fileStore.read();
            if (raw.schema() >= 0 && raw.schema() < CompiliumConfigSchema.CURRENT_SCHEMA_VERSION) {
                Map<String, Object> asObjects = new LinkedHashMap<>(raw.values());
                ConfigMigration.MigrationResult result = ConfigMigration.migrate(asObjects, raw.schema());
                Map<String, Object> known = new LinkedHashMap<>();
                Map<String, String> unknown = new LinkedHashMap<>();
                for (Map.Entry<String, Object> e : result.migratedConfig().entrySet()) {
                    if (CompiliumConfigSchema.isKnownKey(e.getKey())) {
                        try {
                            known.put(e.getKey(), coerceMigratedValue(e.getKey(), e.getValue()));
                        } catch (RuntimeException invalid) {
                            // Keep schema default for invalid legacy field.
                        }
                    } else if (e.getValue() != null) {
                        unknown.put(e.getKey(), String.valueOf(e.getValue()));
                    }
                }
                Map<String, Object> merged = new LinkedHashMap<>(CompiliumConfigSchema.defaultsMap());
                merged.putAll(known);
                merged.put(ConfigMigration.VERSION_KEY, CompiliumConfigSchema.CURRENT_SCHEMA_VERSION);
                loaded = CompiliumConfigSnapshot.validated(
                        CompiliumConfigSchema.CURRENT_SCHEMA_VERSION,
                        0L,
                        merged,
                        unknown
                );
                fileStore.write(loaded.toTransactionSnapshot());
                migrated = true;
                migrationSummary = "Migrated settings.dat v" + result.fromVersion() + " -> v" + result.toVersion()
                        + " (keys=" + result.migratedKeys().size() + ", defaults=" + result.initializedDefaults().size() + ")";
                if (!result.migratedKeys().isEmpty()) {
                    migrationSummary += "; normalized: " + String.join(", ", result.migratedKeys());
                }
            } else {
                loaded = CompiliumConfigSnapshot.fromTransactionSnapshot(raw, 0L);
            }
        } catch (Exception readFailure) {
            corrupt = true;
            Path backupPath = settingsPath.resolveSibling(settingsPath.getFileName() + ".bak");
            if (Files.exists(backupPath)) {
                try {
                    // Validate backup schema BEFORE overwriting primary file.
                    ConfigTransactions.Snapshot rawBackup = fileStore.readBackup();
                    loaded = CompiliumConfigSnapshot.fromTransactionSnapshot(rawBackup, 0L);
                    // Keep the exact primary bytes for manual recovery before replacement.
                    ConfigBackup.preserve(settingsPath);
                    fileStore.recoverBackup();
                    recovered = true;
                    errorMessage = "Primary config corrupted (" + readFailure.getMessage() + "); recovered from backup.";
                } catch (Exception backupFailure) {
                    throw new IOException("Configuration and backup are both corrupted: " + readFailure.getMessage(), backupFailure);
                }
            } else {
                try {
                    ConfigBackup.preserve(settingsPath);
                    Files.deleteIfExists(settingsPath);
                } catch (IOException ignored) { }
                loaded = CompiliumConfigSnapshot.defaults();
                fileStore.write(loaded.toTransactionSnapshot());
                recovered = true;
                errorMessage = "Configuration corrupted and no backup available (" + readFailure.getMessage() + "); recovered to safe defaults.";
            }
        }

        return new CompiliumConfigService(
                fileStore,
                loaded,
                new StartupReport(migrated, recovered, corrupt, migrationSummary, errorMessage)
        );
    }

    /** Creates a service backed by a custom {@link ConfigTransactions.Store} (primarily for testing). */
    public static CompiliumConfigService withStore(ConfigTransactions.Store store) throws IOException {
        ConfigTransactions.Snapshot raw = store.read();
        CompiliumConfigSnapshot initial = CompiliumConfigSnapshot.fromTransactionSnapshot(raw, 0L);
        return new CompiliumConfigService(store, initial, new StartupReport(false, false, false, "none", ""));
    }

    private static Object coerceMigratedValue(String key, Object raw) {
        CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(key);
        if (def == null || raw == null) return raw;
        return switch (def.type()) {
            case DOUBLE -> raw instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(raw));
            case INT -> raw instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(raw));
            case BOOLEAN -> {
                if (raw instanceof Boolean b) yield b;
                String value = String.valueOf(raw);
                if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) throw new IllegalArgumentException("Invalid boolean");
                yield Boolean.parseBoolean(value);
            }
            case STRING -> String.valueOf(raw);
            case STRING_LIST -> {
                if (!(raw instanceof List<?> l)) throw new IllegalArgumentException("Invalid list");
                yield l.stream().map(String::valueOf).toList();
            }
        };
    }

    public StartupReport startupReport() {
        return startupReport;
    }

    public CompiliumConfigSnapshot committed() {
        return state.committed();
    }

    public CompiliumConfigSnapshot effective() {
        return state.effective();
    }

    public boolean recoveryRequired() {
        return transactions.recoveryRequired();
    }

    public Set<String> pendingRestartKeys() {
        return computePendingRestartKeys(state);
    }

    private static Set<String> computePendingRestartKeys(SnapshotPair pair) {
        CompiliumConfigSnapshot eff = pair.effective();
        CompiliumConfigSnapshot com = pair.committed();
        Set<String> pending = new LinkedHashSet<>();
        for (CompiliumConfigSchema.SettingDefinition def : CompiliumConfigSchema.definitions()) {
            if (def.applyPolicy() == CompiliumConfigSchema.ApplyPolicy.RESTART_REQUIRED
                    && !Objects.equals(eff.getRaw(def.key()), com.getRaw(def.key()))) {
                pending.add(def.key());
            }
        }
        return Collections.unmodifiableSet(pending);
    }

    public void addListener(SnapshotListener listener) {
        listeners.addIfAbsent(Objects.requireNonNull(listener, "listener"));
    }

    public void removeListener(SnapshotListener listener) {
        listeners.remove(listener);
    }

    public EditSession beginEdit() {
        return new EditSession(transactions.edit(), state.committed());
    }

    private void publishInternal(ConfigTransactions.Snapshot txSnap) throws Exception {
        SnapshotPair prev = this.state;
        CompiliumConfigSnapshot prevCommitted = prev.committed();
        CompiliumConfigSnapshot prevEffective = prev.effective();
        // If ConfigTransactions is rolling back to base after a listener failure, preserve prevCommitted's revision.
        boolean isRollback = txSnap.equals(prevCommitted.toTransactionSnapshot());
        long nextRev = isRollback ? prevCommitted.revision() : prevCommitted.revision() + 1;
        CompiliumConfigSnapshot nextCommitted = isRollback
                ? prevCommitted
                : CompiliumConfigSnapshot.fromTransactionSnapshot(txSnap, nextRev);
        CompiliumConfigSnapshot nextEffective = isRollback
                ? prevEffective
                : prevEffective.withAppliedEffectivePolicies(nextCommitted);
        // Notify listeners BEFORE publishing the new SnapshotPair so concurrent readers
        // never observe speculative state if a listener fails.
        for (SnapshotListener listener : listeners) {
            listener.onPublished(nextEffective, nextCommitted);
        }
        this.state = new SnapshotPair(nextCommitted, nextEffective);
    }

    /** Isolated staged editing session; never mutates live config until {@link #apply()} succeeds. */
    public final class EditSession {
        private final ConfigTransactions.Session txSession;
        private final CompiliumConfigSnapshot base;
        private final Map<String, Object> stagedValues;

        private EditSession(ConfigTransactions.Session txSession, CompiliumConfigSnapshot base) {
            this.txSession = txSession;
            this.base = base;
            this.stagedValues = new LinkedHashMap<>(base.asMap());
        }

        public synchronized CompiliumConfigSnapshot base() {
            return base;
        }

        public synchronized Object get(String key) {
            return stagedValues.get(key);
        }

        public synchronized boolean getBoolean(String key) {
            return (Boolean) stagedValues.get(key);
        }

        public synchronized int getInt(String key) {
            return (Integer) stagedValues.get(key);
        }

        public synchronized double getDouble(String key) {
            return (Double) stagedValues.get(key);
        }

        public synchronized String getString(String key) {
            return (String) stagedValues.get(key);
        }

        @SuppressWarnings("unchecked")
        public synchronized List<String> getStringList(String key) {
            return (List<String>) stagedValues.get(key);
        }

        public synchronized void set(String key, Object value) {
            CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(key);
            if (def == null) {
                throw new IllegalArgumentException("Unknown setting key: " + key);
            }
            Object normalized = value instanceof List<?> list
                    ? List.copyOf(list.stream().map(String::valueOf).toList())
                    : value;
            stagedValues.put(key, normalized);
            txSession.set(key, CompiliumConfigSchema.encodeValue(def, normalized));
        }

        public synchronized void resetEdits() {
            stagedValues.clear();
            stagedValues.putAll(base.asMap());
            txSession.reset();
        }

        public synchronized void stageDefaults() {
            Map<String, Object> defaults = CompiliumConfigSchema.defaultsMap();
            stagedValues.clear();
            stagedValues.putAll(defaults);
            stagedValues.put("general.configVersion", base.schemaVersion());
            CompiliumConfigSnapshot defSnap = CompiliumConfigSnapshot.validated(
                    base.schemaVersion(), base.revision(), stagedValues, base.unknownFields());
            txSession.defaults(defSnap.toTransactionSnapshot().values());
        }

        public synchronized boolean isDirty() {
            return !stagedValues.equals(base.asMap());
        }

        public synchronized Set<String> dirtyKeys() {
            Set<String> keys = new LinkedHashSet<>();
            for (Map.Entry<String, Object> e : stagedValues.entrySet()) {
                if (!Objects.equals(e.getValue(), base.asMap().get(e.getKey()))) {
                    keys.add(e.getKey());
                }
            }
            return Collections.unmodifiableSet(keys);
        }

        public synchronized void cancel() {
            txSession.cancel();
        }

        public synchronized CommitResult apply()
                throws IOException, ConfigTransactions.ConflictException, ConfigTransactions.ApplyException {
            // Pre-validate typed values and cross-setting constraints before touching disk.
            CompiliumConfigSnapshot candidate = CompiliumConfigSnapshot.validated(
                    base.schemaVersion(), base.revision() + 1, stagedValues, base.unknownFields());
            boolean reloadRequired = false;
            for (String key : dirtyKeys()) {
                CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(key);
                if (def != null && (def.applyPolicy() == CompiliumConfigSchema.ApplyPolicy.RESOURCE_RELOAD
                        || def.applyPolicy() == CompiliumConfigSchema.ApplyPolicy.RENDERER_RELOAD)) {
                    reloadRequired = true;
                }
            }
            txSession.apply();
            SnapshotPair published = state;
            return new CommitResult(
                    published.committed().revision(),
                    published.committed(),
                    published.effective(),
                    computePendingRestartKeys(published),
                    reloadRequired
            );
        }
    }

    public static final List<String> RECOMMENDED_OPTIMIZATION_KEYS = List.of(
            "optimization.skipEmptyParticleBuckets",
            "optimization.particleProviderCache",
            "optimization.entityCullingNoAlloc",
            "optimization.blockEntityDistanceNoAlloc",
            "optimization.fontWidthCache",
            "optimization.stringSplitterWidthNoAlloc",
            "optimization.stringSplitterExtendedNoAlloc",
            "optimization.entityNameTagNoAlloc"
    );

    public record RecommendationResult(
            List<String> enabledKeys,
            List<String> alreadyEnabledKeys,
            List<String> compatibilityRestrictedKeys,
            List<String> restartRequiredKeys,
            CommitResult commitResult
    ) { }

    /**
     * Stages all compatible, quality-preserving core optimizations into the given transactional
     * {@link EditSession} without altering visual quality or adaptive permissions.
     * Supports Apply, Cancel, and rollback via the caller's session.
     */
    public static RecommendationResult stageRecommendedOptimizations(
            EditSession edit,
            ModCompatibility.EnvironmentSnapshot env
    ) {
        Objects.requireNonNull(edit, "edit");
        ModCompatibility.OculusState oculus = env != null ? env.oculusState() : ModCompatibility.OculusState.ABSENT;
        List<String> enabled = new ArrayList<>();
        List<String> alreadyEnabled = new ArrayList<>();
        List<String> restricted = new ArrayList<>();
        List<String> restartReq = new ArrayList<>();

        for (String key : RECOMMENDED_OPTIMIZATION_KEYS) {
            String featureId = featureIdForOptimizationKey(key);
            FeatureCompatibilityRegistry.FeatureStatus st = FeatureCompatibilityRegistry.evaluate(
                    featureId, true, true, false, true, true, oculus, env);
            if (!st.effective()) {
                restricted.add(key);
                continue;
            }
            if (edit.getBoolean(key)) {
                alreadyEnabled.add(key);
            } else {
                edit.set(key, true);
                enabled.add(key);
            }
            CompiliumConfigSchema.SettingDefinition def = CompiliumConfigSchema.definition(key);
            if (def != null && def.applyPolicy() == CompiliumConfigSchema.ApplyPolicy.RESTART_REQUIRED) {
                restartReq.add(key);
            }
        }
        return new RecommendationResult(
                List.copyOf(enabled),
                List.copyOf(alreadyEnabled),
                List.copyOf(restricted),
                List.copyOf(restartReq),
                null
        );
    }

    /**
     * Applies recommended quality-preserving optimizations atomically via a transactional {@link EditSession}.
     */
    public RecommendationResult applyRecommendedOptimizations(ModCompatibility.EnvironmentSnapshot env)
            throws IOException, ConfigTransactions.ConflictException, ConfigTransactions.ApplyException {
        EditSession edit = beginEdit();
        RecommendationResult staged = stageRecommendedOptimizations(edit, env);
        CommitResult commit = edit.isDirty() ? edit.apply() : null;
        return new RecommendationResult(
                staged.enabledKeys(),
                staged.alreadyEnabledKeys(),
                staged.compatibilityRestrictedKeys(),
                staged.restartRequiredKeys(),
                commit
        );
    }

    private static String featureIdForOptimizationKey(String key) {
        return switch (key) {
            case "optimization.skipEmptyParticleBuckets" -> "skip_empty_particle_buckets";
            case "optimization.particleProviderCache" -> "particle_provider_cache";
            case "optimization.entityCullingNoAlloc" -> "entity_culling_no_alloc";
            case "optimization.blockEntityDistanceNoAlloc" -> "block_entity_distance_no_alloc";
            case "optimization.fontWidthCache" -> "font_width_cache";
            case "optimization.stringSplitterWidthNoAlloc" -> "string_splitter_width_no_alloc";
            case "optimization.stringSplitterExtendedNoAlloc" -> "string_splitter_extended_no_alloc";
            case "optimization.entityNameTagNoAlloc" -> "entity_name_tag_no_alloc";
            default -> key;
        };
    }
}
