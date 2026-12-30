package com.soumyajit.compilium.compatibility;

import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dependency-aware compatibility and capability detector.
 * Caches Oculus IrisApi reflection lookups to avoid per-frame Class.forName overhead
 * while failing conservatively to UNKNOWN on any API or invocation error.
 * Optional mod classes are never resolved directly at link time.
 */
public final class ModCompatibility {
    public enum OculusState {
        ABSENT,
        SHADERS_DISABLED,
        SHADERS_ENABLED,
        UNKNOWN
    }

    public enum ModVersionStatus {
        ABSENT,
        SUPPORTED,
        UNSUPPORTED,
        UNKNOWN_VERSION
    }

    /**
     * Explicit compatibility policy for standalone mods that overlap with Compilium's
     * embedded renderer, integrated optimization modules, or native Extras parity.
     */
    public enum CompatibilityPolicy {
        /** Provided internally inside Compilium's jar (do not install separately). */
        EMBEDDED_COMPATIBILITY_PROVIDER,
        /** Compilium defers its embedded module to the standalone mod when installed. */
        DEFER_TO_STANDALONE,
        /** Optional client-side mod supported with conservative runtime safety gates. */
        SUPPORTED_OPTIONAL_CLIENT,
        /** Unsupported standalone mod that conflicts with Compilium mixins or screens. */
        INCOMPATIBLE_STANDALONE,
        /** No explicit policy recorded. */
        UNKNOWN
    }

    public record ParsedVersion(int major, int minor, int patch, String qualifier, String raw)
            implements Comparable<ParsedVersion> {
        @Override
        public int compareTo(ParsedVersion other) {
            int cmp = Integer.compare(this.major, other.major);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(this.minor, other.minor);
            if (cmp != 0) return cmp;
            return Integer.compare(this.patch, other.patch);
        }
    }

    public record VersionRange(ParsedVersion minInclusive, ParsedVersion maxExclusive, String spec) {
        public boolean contains(ParsedVersion version) {
            if (version == null) return false;
            if (minInclusive != null && version.compareTo(minInclusive) < 0) return false;
            if (maxExclusive != null && version.compareTo(maxExclusive) >= 0) return false;
            return true;
        }
    }

    public record ModCheckResult(
            String modId,
            boolean loaded,
            String rawVersion,
            ParsedVersion parsedVersion,
            String supportedRange,
            ModVersionStatus status
    ) {
        public boolean supportedOrAbsent() {
            return status == ModVersionStatus.ABSENT || status == ModVersionStatus.SUPPORTED;
        }
    }

    public record EnvironmentSnapshot(
            boolean embeddiumLoaded,
            boolean oculusLoaded,
            boolean modernFixLoaded,
            boolean ferriteCoreLoaded,
            boolean immediatelyFastLoaded,
            OculusState oculusState,
            boolean sodiumExtrasLoaded,
            boolean chlorideLoaded,
            boolean entityCullingLoaded,
            boolean emfLoaded,
            List<String> missingApis,
            List<String> unsupportedVersions,
            boolean shaderStateChanged,
            OculusState previousOculusState
    ) {
        public EnvironmentSnapshot(
                boolean embeddiumLoaded,
                boolean oculusLoaded,
                boolean modernFixLoaded,
                boolean ferriteCoreLoaded,
                boolean immediatelyFastLoaded,
                OculusState oculusState
        ) {
            this(
                    embeddiumLoaded,
                    oculusLoaded,
                    modernFixLoaded,
                    ferriteCoreLoaded,
                    immediatelyFastLoaded,
                    oculusState,
                    false,
                    false,
                    false,
                    false,
                    List.of(),
                    List.of(),
                    false,
                    oculusState
            );
        }

        public boolean hasMissingApis() {
            return missingApis != null && !missingApis.isEmpty();
        }

        public boolean hasUnsupportedVersions() {
            return unsupportedVersions != null && !unsupportedVersions.isEmpty();
        }
    }

    public static final String EMBEDDIUM_RANGE = "[0.3.31,0.4)";
    public static final String OCULUS_RANGE = "[1.8.0,2.0)";
    public static final String FERRITECORE_RANGE = "[6.0.1,7.0)";
    public static final String IMMEDIATELYFAST_RANGE = "[1.5.5,2.0)";
    public static final String MODERNFIX_RANGE = "[5.28.9,6.0)";
    public static final String SODIUM_EXTRAS_RANGE = "[1.0.6,2.0)";
    public static final String CHLORIDE_RANGE = "[2.0.1,3.0)";

    private static final Pattern VERSION_PATTERN =
            Pattern.compile("^(?:v)?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:[+-](.+))?$");

    private static final Map<String, String> SUPPORTED_RANGES = Map.of(
            "embeddium", EMBEDDIUM_RANGE,
            "oculus", OCULUS_RANGE,
            "ferritecore", FERRITECORE_RANGE,
            "immediatelyfast", IMMEDIATELYFAST_RANGE,
            "modernfix", MODERNFIX_RANGE,
            "sodiumextras", SODIUM_EXTRAS_RANGE,
            "embeddium_extra", SODIUM_EXTRAS_RANGE,
            "rubidium_extra", SODIUM_EXTRAS_RANGE,
            "chloride", CHLORIDE_RANGE
    );

    private static final Map<String, CompatibilityPolicy> MOD_POLICIES = Map.ofEntries(
            Map.entry("embeddium", CompatibilityPolicy.EMBEDDED_COMPATIBILITY_PROVIDER),
            Map.entry("rubidium", CompatibilityPolicy.EMBEDDED_COMPATIBILITY_PROVIDER),
            Map.entry("ferritecore", CompatibilityPolicy.DEFER_TO_STANDALONE),
            Map.entry("modernfix", CompatibilityPolicy.DEFER_TO_STANDALONE),
            Map.entry("immediatelyfast", CompatibilityPolicy.DEFER_TO_STANDALONE),
            Map.entry("oculus", CompatibilityPolicy.SUPPORTED_OPTIONAL_CLIENT),
            Map.entry("iris", CompatibilityPolicy.SUPPORTED_OPTIONAL_CLIENT),
            Map.entry("sodium", CompatibilityPolicy.INCOMPATIBLE_STANDALONE),
            Map.entry("sodiumextras", CompatibilityPolicy.INCOMPATIBLE_STANDALONE),
            Map.entry("embeddium_extra", CompatibilityPolicy.INCOMPATIBLE_STANDALONE),
            Map.entry("rubidium_extra", CompatibilityPolicy.INCOMPATIBLE_STANDALONE),
            Map.entry("chloride", CompatibilityPolicy.INCOMPATIBLE_STANDALONE),
            Map.entry("textrues_embeddium_options", CompatibilityPolicy.INCOMPATIBLE_STANDALONE)
    );

    public static CompatibilityPolicy policyFor(String modId) {
        if (modId == null) {
            return CompatibilityPolicy.UNKNOWN;
        }
        return MOD_POLICIES.getOrDefault(modId, CompatibilityPolicy.UNKNOWN);
    }

    public static Map<String, CompatibilityPolicy> allPolicies() {
        return MOD_POLICIES;
    }

    public static boolean isIncompatibleStandaloneMod(String modId) {
        return policyFor(modId) == CompatibilityPolicy.INCOMPATIBLE_STANDALONE;
    }

    private static volatile boolean irisLookupAttempted;
    private static volatile Method irisGetInstance;
    private static volatile Method irisIsShaderPackInUse;

    private ModCompatibility() { }

    public static ParsedVersion parseVersion(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "missing".equalsIgnoreCase(trimmed) || "unavailable".equalsIgnoreCase(trimmed)) {
            return null;
        }
        Matcher m = VERSION_PATTERN.matcher(trimmed);
        if (!m.matches()) {
            return null;
        }
        try {
            int major = Integer.parseInt(m.group(1));
            int minor = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
            int patch = m.group(3) != null ? Integer.parseInt(m.group(3)) : 0;
            String qualifier = m.group(4) != null ? m.group(4) : "";
            return new ParsedVersion(major, minor, patch, qualifier, trimmed);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static VersionRange parseRange(String spec) {
        if (spec == null || spec.isBlank()) return null;
        String s = spec.trim();
        if (!s.startsWith("[") || (!s.endsWith(")") && !s.endsWith("]"))) {
            ParsedVersion exact = parseVersion(s);
            return exact == null ? null : new VersionRange(exact, null, s);
        }
        String inner = s.substring(1, s.length() - 1);
        String[] parts = inner.split(",", -1);
        if (parts.length != 2) return null;
        ParsedVersion min = parts[0].isBlank() ? null : parseVersion(parts[0]);
        ParsedVersion max = parts[1].isBlank() ? null : parseVersion(parts[1]);
        if (min == null && max == null) return null;
        return new VersionRange(min, max, s);
    }

    public static ModCheckResult checkModVersion(String modId, boolean loaded, String rawVersion, String supportedRange) {
        if (!loaded) {
            return new ModCheckResult(modId, false, "missing", null, supportedRange, ModVersionStatus.ABSENT);
        }
        ParsedVersion parsed = parseVersion(rawVersion);
        if (parsed == null) {
            return new ModCheckResult(modId, true, rawVersion == null ? "unknown" : rawVersion,
                    null, supportedRange, ModVersionStatus.UNKNOWN_VERSION);
        }
        VersionRange range = parseRange(supportedRange);
        boolean ok = range == null || range.contains(parsed);
        return new ModCheckResult(modId, true, rawVersion, parsed, supportedRange,
                ok ? ModVersionStatus.SUPPORTED : ModVersionStatus.UNSUPPORTED);
    }

    public static boolean isModVersionSupported(String modId, String rawVersion) {
        if (modId == null) return false;
        String range = SUPPORTED_RANGES.get(modId);
        if (range == null) return parseVersion(rawVersion) != null;
        return checkModVersion(modId, true, rawVersion, range).status() == ModVersionStatus.SUPPORTED;
    }

    public static boolean isEmbeddiumVersionSupported(String rawVersion) {
        return isModVersionSupported("embeddium", rawVersion);
    }

    public static ModCheckResult checkEmbeddium() {
        return checkLoadedMod("embeddium", EMBEDDIUM_RANGE);
    }

    public static ModCheckResult checkOculus() {
        return checkLoadedMod("oculus", OCULUS_RANGE);
    }

    public static ModCheckResult checkFerriteCore() {
        return checkLoadedMod("ferritecore", FERRITECORE_RANGE);
    }

    public static ModCheckResult checkImmediatelyFast() {
        return checkLoadedMod("immediatelyfast", IMMEDIATELYFAST_RANGE);
    }

    public static ModCheckResult checkModernFix() {
        return checkLoadedMod("modernfix", MODERNFIX_RANGE);
    }

    public static ModCheckResult checkSodiumExtras() {
        if (isModLoaded("sodiumextras")) {
            return checkLoadedMod("sodiumextras", SODIUM_EXTRAS_RANGE);
        }
        if (isModLoaded("embeddium_extra")) {
            return checkLoadedMod("embeddium_extra", SODIUM_EXTRAS_RANGE);
        }
        if (isModLoaded("rubidium_extra")) {
            return checkLoadedMod("rubidium_extra", SODIUM_EXTRAS_RANGE);
        }
        return new ModCheckResult("sodiumextras", false, "missing", null, SODIUM_EXTRAS_RANGE, ModVersionStatus.ABSENT);
    }

    public static ModCheckResult checkChloride() {
        return checkLoadedMod("chloride", CHLORIDE_RANGE);
    }

    public static boolean isClassPresent(String className) {
        if (className == null || className.isEmpty()) return false;
        try {
            Class.forName(className, false, ModCompatibility.class.getClassLoader());
            return true;
        } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
            return false;
        }
    }

    public static EnvironmentSnapshot captureEnvironment(
            OculusState previousOculusState,
            boolean cloudApiAvailable,
            boolean sectionFilterApiAvailable
    ) {
        boolean embeddium = isModLoaded("embeddium");
        boolean oculus = isModLoaded("oculus");
        boolean modernFix = modernFixLoaded();
        boolean ferriteCore = ferriteCoreLoaded();
        boolean immediatelyFast = immediatelyFastLoaded();
        boolean sodiumExtras = sodiumExtrasLoaded();
        boolean chloride = chlorideLoaded();
        boolean entityCulling = entityCullingLoaded();
        boolean emf = emfLoaded();
        OculusState currentOculus = detectCurrentOculusState();

        Map<String, ModCheckResult> checks = new LinkedHashMap<>();
        checks.put("embeddium", checkEmbeddium());
        checks.put("oculus", checkOculus());
        checks.put("ferritecore", checkFerriteCore());
        checks.put("immediatelyfast", checkImmediatelyFast());
        checks.put("modernfix", checkModernFix());
        checks.put("sodiumextras", checkSodiumExtras());
        checks.put("chloride", checkChloride());

        return evaluateEnvironment(
                embeddium,
                oculus,
                modernFix,
                ferriteCore,
                immediatelyFast,
                sodiumExtras,
                chloride,
                entityCulling,
                emf,
                previousOculusState,
                currentOculus,
                cloudApiAvailable,
                sectionFilterApiAvailable,
                checks
        );
    }

    public static EnvironmentSnapshot evaluateEnvironment(
            boolean embeddiumLoaded,
            boolean oculusLoaded,
            boolean modernFixLoaded,
            boolean ferriteCoreLoaded,
            boolean immediatelyFastLoaded,
            boolean sodiumExtrasLoaded,
            boolean chlorideLoaded,
            boolean entityCullingLoaded,
            boolean emfLoaded,
            OculusState previousOculusState,
            OculusState currentOculusState,
            boolean cloudApiAvailable,
            boolean sectionFilterApiAvailable,
            Map<String, ModCheckResult> versionChecks
    ) {
        List<String> missingApis = new ArrayList<>();
        if (!embeddiumLoaded) {
            missingApis.add("embeddium");
        } else {
            if (!cloudApiAvailable) missingApis.add("embeddium:ModifyCloudRenderingEvent");
            if (!sectionFilterApiAvailable) missingApis.add("embeddium:RenderSectionDistanceFilterEvent");
        }
        if (oculusLoaded && currentOculusState == OculusState.UNKNOWN) {
            missingApis.add("oculus:IrisApi");
        }

        List<String> unsupported = new ArrayList<>();
        if (versionChecks != null) {
            for (ModCheckResult result : versionChecks.values()) {
                if (result != null && result.loaded()
                        && (result.status() == ModVersionStatus.UNSUPPORTED
                        || result.status() == ModVersionStatus.UNKNOWN_VERSION)) {
                    unsupported.add(result.modId() + ":" + result.rawVersion()
                            + " (expected " + result.supportedRange() + ")");
                }
            }
        }

        boolean transitioned = previousOculusState != null && previousOculusState != currentOculusState;
        return new EnvironmentSnapshot(
                embeddiumLoaded,
                oculusLoaded,
                modernFixLoaded,
                ferriteCoreLoaded,
                immediatelyFastLoaded,
                currentOculusState,
                sodiumExtrasLoaded,
                chlorideLoaded,
                entityCullingLoaded,
                emfLoaded,
                List.copyOf(missingApis),
                List.copyOf(unsupported),
                transitioned,
                previousOculusState == null ? currentOculusState : previousOculusState
        );
    }

    /** Lightweight live query for render-tick safety gates; does not build a full environment snapshot. */
    public static OculusState detectCurrentOculusState() {
        try {
            ModList mods = ModList.get();
            return mods == null ? OculusState.UNKNOWN : detectOculusState(mods.isLoaded("oculus"));
        } catch (Throwable ignored) {
            return OculusState.UNKNOWN;
        }
    }

    public static boolean needsRenderTickSnapshot(OculusState previous, OculusState current, int manualCap) {
        return manualCap > 0 || current == null || current != previous;
    }

    /** Oculus can rebuild a shader pipeline without changing the public shader-enabled state. */
    public static int shaderPipelineGeneration(OculusState state) {
        if (state == OculusState.ABSENT || state == OculusState.UNKNOWN || PipelineAccess.GET_GENERATION == null) return 0;
        try {
            Object manager = PipelineAccess.GET_MANAGER.invoke(null);
            return manager == null ? 0 : (int) PipelineAccess.GET_GENERATION.invoke(manager);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return 0;
        }
    }

    /** Returns a lightweight identifier for the currently selected Oculus shaderpack, or "" when absent/unavailable. */
    public static String activeShaderPackKey(OculusState state) {
        if (state == OculusState.ABSENT || state == OculusState.UNKNOWN || state == OculusState.SHADERS_DISABLED) {
            return "";
        }
        if (PipelineAccess.GET_CURRENT_PACK_NAME == null) {
            return "";
        }
        try {
            Object name = PipelineAccess.GET_CURRENT_PACK_NAME.invoke(null);
            return name instanceof String s ? s : "";
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return "";
        }
    }

    private static final class PipelineAccess {
        private static final Method GET_MANAGER;
        private static final Method GET_GENERATION;
        private static final Method GET_CURRENT_PACK_NAME;

        static {
            Method manager = null;
            Method generation = null;
            Method packName = null;
            try {
                Class<?> irisClass = Class.forName("net.irisshaders.iris.Iris");
                manager = irisClass.getMethod("getPipelineManager");
                generation = manager.getReturnType().getMethod("getVersionCounterForSodiumShaderReload");
                try {
                    packName = irisClass.getMethod("getCurrentPackName");
                } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                    packName = null;
                }
            } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                // The public IrisApi shader state and renderer reload hooks still apply.
            }
            GET_MANAGER = manager;
            GET_GENERATION = generation;
            GET_CURRENT_PACK_NAME = packName;
        }
    }

    public static OculusState detectOculusState(boolean oculusLoaded) {
        if (!oculusLoaded) {
            return OculusState.ABSENT;
        }
        try {
            if (!irisLookupAttempted) {
                synchronized (ModCompatibility.class) {
                    if (!irisLookupAttempted) {
                        try {
                            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                            irisGetInstance = apiClass.getMethod("getInstance");
                            irisIsShaderPackInUse = apiClass.getMethod("isShaderPackInUse");
                        } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                            irisGetInstance = null;
                            irisIsShaderPackInUse = null;
                        } finally {
                            irisLookupAttempted = true;
                        }
                    }
                }
            }
            if (irisGetInstance == null || irisIsShaderPackInUse == null) {
                return OculusState.UNKNOWN;
            }
            Object api = irisGetInstance.invoke(null);
            if (api == null) {
                return OculusState.UNKNOWN;
            }
            Object result = irisIsShaderPackInUse.invoke(api);
            if (result instanceof Boolean inUse) {
                return inUse ? OculusState.SHADERS_ENABLED : OculusState.SHADERS_DISABLED;
            }
            return OculusState.UNKNOWN;
        } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
            return OculusState.UNKNOWN;
        }
    }

    public static boolean canAdjustParticleBudget(OculusState state) {
        // CPU-side ambient particle admission runs before shader rendering.
        return AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.PARTICLE_BUDGET, state);
    }

    public static boolean canAdjustEntityDistance(OculusState state) {
        // Entity distance scaling is a standard Minecraft option honored cleanly.
        return AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.ENTITY_DISTANCE, state);
    }

    public static boolean canAdjustEntityShadows(OculusState state) {
        // When shaders are active, Oculus uses shader shadow maps rather than vanilla ground shadows.
        return AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.ENTITY_SHADOWS, state);
    }

    public static boolean canAdjustCloudDistance(OculusState state) {
        // Shaderpacks often replace Embeddium's cloud renderer when shaders are enabled.
        return AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.CLOUD_DISTANCE, state);
    }

    public static boolean canAdjustSectionDistance(OculusState state) {
        // Conservative gate: avoid mismatching shader shadow-frustum distances when shaders are active.
        return AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.SECTION_DISTANCE, state);
    }

    public static boolean canAdjustBlockEntityDistance(OculusState state) {
        // Conservative gate: avoid clipping block entities inside shader shadow passes.
        return AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.BLOCK_ENTITY_DISTANCE, state);
    }

    public static boolean canAdjustTextureAnimations(OculusState state) {
        // Shader packs may depend on animation timing; no shader compatibility evidence yet.
        return AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.TEXTURE_ANIMATIONS, state);
    }

    public static boolean canAdjustAmbientTicks(OculusState state) {
        // Client-side ambient particle tick scaling runs before rendering.
        return AdaptiveFeatureRegistry.shaderPermits(AdaptiveFeatureRegistry.Feature.AMBIENT_TICKS, state);
    }

    public static String describeRestriction(String actionId, OculusState state) {
        if (state == OculusState.SHADERS_ENABLED) {
            return actionId + " restricted while Oculus shaders are active";
        }
        if (state == OculusState.UNKNOWN) {
            return actionId + " restricted because Oculus shader state could not be verified";
        }
        return "permitted";
    }

    public static boolean entityCullingLoaded() {
        return isModLoaded("entityculling");
    }

    public static boolean emfLoaded() {
        return isModLoaded("entity_model_features") || isModLoaded("emf");
    }

    public static boolean modernFixLoaded() {
        return isModLoaded("modernfix");
    }

    public static boolean ferriteCoreLoaded() {
        return isModLoaded("ferritecore");
    }

    public static boolean immediatelyFastLoaded() {
        return isModLoaded("immediatelyfast");
    }

    public static boolean sodiumExtrasLoaded() {
        return isModLoaded("sodiumextras") || isModLoaded("embeddium_extra") || isModLoaded("rubidium_extra");
    }

    public static boolean chlorideLoaded() {
        return isModLoaded("chloride");
    }

    public static String embeddiumVersion() {
        return modVersion("embeddium");
    }

    public static String modVersion(String modId) {
        try {
            ModList modList = ModList.get();
            if (modList == null) {
                return "unavailable";
            }
            return modList.getModContainerById(modId)
                    .map(c -> c.getModInfo().getVersion().toString())
                    .orElse("missing");
        } catch (Throwable ignored) {
            return "unavailable";
        }
    }

    public static String activeRestrictionSummary(OculusState state) {
        if (state == null) {
            return "unverified state: restricted [all adaptive actions]";
        }
        List<String> restricted = new ArrayList<>(5);
        if (!canAdjustEntityShadows(state)) {
            restricted.add("entity_shadows");
        }
        if (!canAdjustCloudDistance(state)) {
            restricted.add("cloud_distance");
        }
        if (!canAdjustSectionDistance(state)) {
            restricted.add("section_distance");
        }
        if (!canAdjustBlockEntityDistance(state)) {
            restricted.add("block_entity_distance");
        }
        if (!canAdjustTextureAnimations(state)) {
            restricted.add("texture_animations");
        }
        if (restricted.isEmpty()) {
            return "none";
        }
        String reason = state == OculusState.SHADERS_ENABLED
                ? "Oculus shaders active"
                : "Oculus shader state unverified";
        return reason + ": restricted [" + String.join(", ", restricted) + "]";
    }

    private static ModCheckResult checkLoadedMod(String modId, String supportedRange) {
        boolean loaded = isModLoaded(modId);
        String version = loaded ? modVersion(modId) : "missing";
        return checkModVersion(modId, loaded, version, supportedRange);
    }

    private static boolean isModLoaded(String modId) {
        try {
            ModList modList = ModList.get();
            return modList != null && modList.isLoaded(modId);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
