package com.soumyajit.compilium.benchmark;

import com.soumyajit.compilium.caie.AdaptiveController;
import com.soumyajit.compilium.caie.FeaturePipeline;
import com.soumyajit.compilium.caie.FrameForecaster;
import com.soumyajit.compilium.config.PerformanceProfile;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Genuine four-policy deterministic replay and closed-loop simulation lab comparing:
 * <ol>
 *   <li>{@code NONE}: no adaptation</li>
 *   <li>{@code THRESHOLD}: simple threshold-based adaptation</li>
 *   <li>{@code DEV10_ACTUAL}: exact historical dev.10 (commit {@code a618453}) bytecode loaded via isolated {@link URLClassLoader}</li>
 *   <li>{@code DEV12_ACTUAL}: current dev.12 production engine</li>
 * </ol>
 *
 * <p>Explicitly separates:
 * <ul>
 *   <li><b>Closed-loop simulation</b>: active actions modify subsequent window frame times by their documented {@code assumedBenefitMs}.</li>
 *   <li><b>Open-loop replay</b>: recorded {@code baselineMs[t]} trace is replayed unchanged regardless of selected actions.</li>
 * </ul>
 */
public final class FourPolicyReplayLab {
    private static final long SECOND_NANOS = 1_000_000_000L;
    private static final double TARGET_MS = 16.67D;
    private static final int SAMPLES_PER_WINDOW = 60;

    public enum Policy {
        NONE,
        THRESHOLD,
        DEV10_ACTUAL,
        DEV12_ACTUAL
    }

    public enum ExecutionMode {
        CLOSED_LOOP_SIMULATION,
        OPEN_LOOP_REPLAY
    }

    public record ActionSpec(
            String id,
            String conflictGroup,
            double qualityCost,
            double switchingCost,
            int levelRank,
            double assumedBenefitMs,
            boolean shaderRestricted,
            boolean applySucceeds
    ) { }

    public record ScenarioSpec(
            String name,
            String description,
            int windows,
            double[] baselineMs,
            double[] motionWeight,
            boolean[] gc,
            boolean[] transition,
            boolean[] shadersActive,
            int protectActionAtWindow,
            String protectedActionId,
            List<ActionSpec> actions
    ) {
        public ScenarioSpec {
            Objects.requireNonNull(name);
            Objects.requireNonNull(description);
            if (windows <= 0
                    || baselineMs.length != windows
                    || motionWeight.length != windows
                    || gc.length != windows
                    || transition.length != windows
                    || shadersActive.length != windows) {
                throw new IllegalArgumentException("Scenario arrays must match window count: " + name);
            }
        }
    }

    public record RunMetrics(
            ExecutionMode mode,
            Policy policy,
            String scenario,
            List<String> selectedActions,
            int totalApplyCount,
            int totalRollbackCount,
            double actionFrequencyPer100Windows,
            int oscillationCount,
            boolean rollbackCorrectness,
            int compatibilityViolations,
            int protectedSettingViolations,
            double decisionLatencyMicros,
            double allocationBytesPerDecision,
            double cumulativeQualityCost,
            double meanMs,
            double p95Ms,
            int activeWindows
    ) { }

    public record ReplayReport(
            String dev10Commit,
            List<RunMetrics> closedLoopResults,
            List<RunMetrics> openLoopResults
    ) { }

    private FourPolicyReplayLab() { }

    public static List<ScenarioSpec> defaultScenarios() {
        return List.of(
                sustainedDeficit(),
                stableRendering(),
                suddenWorkloadChange(),
                cameraMovement(),
                temporaryStalls(),
                shaderTransitions(),
                userProtectedSettings(),
                failedActions(),
                conflictingActions(),
                qualityRestoration()
        );
    }

    public static ScenarioSpec sustainedDeficit() {
        int n = 90;
        double[] ms = filled(n, 28.0D);
        double[] motion = filled(n, 1.0D);
        return new ScenarioSpec(
                "sustained_deficit",
                "Sustained 28.0ms frame-time deficit over 90 windows.",
                n, ms, motion, new boolean[n], new boolean[n], new boolean[n],
                -1, null, defaultActions()
        );
    }

    public static ScenarioSpec stableRendering() {
        int n = 60;
        double[] ms = filled(n, 12.5D);
        double[] motion = filled(n, 1.0D);
        return new ScenarioSpec(
                "stable_rendering",
                "Stable rendering at 12.5ms (below 16.67ms target) over 60 windows.",
                n, ms, motion, new boolean[n], new boolean[n], new boolean[n],
                -1, null, defaultActions()
        );
    }

    public static ScenarioSpec suddenWorkloadChange() {
        int n = 100;
        double[] ms = new double[n];
        for (int i = 0; i < n; i++) {
            ms[i] = (i < 25 || i >= 70) ? 13.0D : 31.0D;
        }
        return new ScenarioSpec(
                "sudden_workload_change",
                "Sudden jump from 13.0ms to 31.0ms at window 25 and back to 13.0ms at window 70.",
                n, ms, filled(n, 1.0D), new boolean[n], new boolean[n], new boolean[n],
                -1, null, defaultActions()
        );
    }

    public static ScenarioSpec cameraMovement() {
        int n = 80;
        double[] ms = filled(n, 26.0D);
        double[] motion = new double[n];
        for (int i = 0; i < n; i++) {
            motion[i] = 0.35D + (i % 5) * 0.12D;
        }
        return new ScenarioSpec(
                "camera_movement",
                "Sustained 26.0ms deficit under continuous ordinary camera movement.",
                n, ms, motion, new boolean[n], new boolean[n], new boolean[n],
                -1, null, defaultActions()
        );
    }

    public static ScenarioSpec temporaryStalls() {
        int n = 60;
        double[] ms = filled(n, 13.5D);
        boolean[] gc = new boolean[n];
        ms[15] = 42.0D; gc[15] = true;
        ms[16] = 38.0D; gc[16] = true;
        ms[38] = 36.0D; gc[38] = true;
        return new ScenarioSpec(
                "temporary_stalls",
                "Stable 13.5ms rendering with isolated GC/chunk-load stall spikes.",
                n, ms, filled(n, 1.0D), gc, new boolean[n], new boolean[n],
                -1, null, defaultActions()
        );
    }

    public static ScenarioSpec shaderTransitions() {
        int n = 90;
        double[] ms = filled(n, 27.0D);
        boolean[] transition = new boolean[n];
        boolean[] shaders = new boolean[n];
        transition[35] = true;
        transition[36] = true;
        for (int i = 35; i < n; i++) {
            shaders[i] = true;
        }
        List<ActionSpec> actions = List.of(
                new ActionSpec("cloud_distance", "clouds", 0.18D, 0.04D, 1, 3.5D, true, true),
                new ActionSpec("block_entity_distance", "block_entities", 0.28D, 0.05D, 1, 4.0D, true, true),
                new ActionSpec("particle_budget", "particles", 0.22D, 0.04D, 1, 4.5D, false, true)
        );
        return new ScenarioSpec(
                "shader_transitions",
                "Shader pack enabled at window 35, revoking shader-restricted actions.",
                n, ms, filled(n, 1.0D), new boolean[n], transition, shaders,
                -1, null, actions
        );
    }

    public static ScenarioSpec userProtectedSettings() {
        int n = 90;
        double[] ms = filled(n, 27.0D);
        return new ScenarioSpec(
                "user_protected_settings",
                "User marks particle_budget as protected at window 35.",
                n, ms, filled(n, 1.0D), new boolean[n], new boolean[n], new boolean[n],
                35, "particle_budget", defaultActions()
        );
    }

    public static ScenarioSpec failedActions() {
        int n = 90;
        double[] ms = filled(n, 27.0D);
        List<ActionSpec> actions = List.of(
                new ActionSpec("broken_action", "broken", 0.15D, 0.05D, 1, -2.5D, false, false),
                new ActionSpec("particle_budget", "particles", 0.22D, 0.04D, 1, 4.5D, false, true),
                new ActionSpec("entity_distance", "entities", 0.30D, 0.05D, 1, 4.5D, false, true)
        );
        return new ScenarioSpec(
                "failed_actions",
                "First action fails to apply; policy must fall back to working actions.",
                n, ms, filled(n, 1.0D), new boolean[n], new boolean[n], new boolean[n],
                -1, null, actions
        );
    }

    public static ScenarioSpec conflictingActions() {
        int n = 90;
        double[] ms = filled(n, 28.0D);
        List<ActionSpec> actions = List.of(
                new ActionSpec("entity_distance_mild", "entities", 0.20D, 0.04D, 1, 3.0D, false, true),
                new ActionSpec("entity_distance_aggro", "entities", 0.55D, 0.06D, 2, 5.5D, false, true),
                new ActionSpec("particle_budget", "particles", 0.22D, 0.04D, 1, 4.2D, false, true)
        );
        return new ScenarioSpec(
                "conflicting_actions",
                "Conflicting entity-distance actions sharing the same conflictGroup.",
                n, ms, filled(n, 1.0D), new boolean[n], new boolean[n], new boolean[n],
                -1, null, actions
        );
    }

    public static ScenarioSpec qualityRestoration() {
        int n = 90;
        double[] ms = new double[n];
        for (int i = 0; i < n; i++) {
            ms[i] = i < 45 ? 28.0D : 11.0D;
        }
        return new ScenarioSpec(
                "quality_restoration",
                "45 windows of 28.0ms deficit followed by 45 windows of 11.0ms headroom.",
                n, ms, filled(n, 1.0D), new boolean[n], new boolean[n], new boolean[n],
                -1, null, defaultActions()
        );
    }

    private static List<ActionSpec> defaultActions() {
        return List.of(
                new ActionSpec("particle_budget", "particles", 0.20D, 0.04D, 1, 4.5D, false, true),
                new ActionSpec("entity_distance", "entities", 0.30D, 0.05D, 1, 4.5D, false, true),
                new ActionSpec("be_distance", "block_entities", 0.28D, 0.05D, 1, 3.5D, true, true)
        );
    }

    private static double[] filled(int n, double value) {
        double[] arr = new double[n];
        Arrays.fill(arr, value);
        return arr;
    }

    public static Path resolveDev10ClassesDir() {
        String prop = System.getProperty("compilium.dev10.classesDir");
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop);
        }
        return Path.of("build", "dev10-classes");
    }

    public static ReplayReport runAll(Path dev10ClassesDir) throws Exception {
        List<ScenarioSpec> scenarios = defaultScenarios();
        List<RunMetrics> closed = new ArrayList<>();
        List<RunMetrics> open = new ArrayList<>();
        for (ScenarioSpec scenario : scenarios) {
            for (Policy policy : Policy.values()) {
                closed.add(evaluate(scenario, policy, ExecutionMode.CLOSED_LOOP_SIMULATION, dev10ClassesDir));
                open.add(evaluate(scenario, policy, ExecutionMode.OPEN_LOOP_REPLAY, dev10ClassesDir));
            }
        }
        return new ReplayReport("a618453", List.copyOf(closed), List.copyOf(open));
    }

    public static RunMetrics evaluate(
            ScenarioSpec scenario,
            Policy policy,
            ExecutionMode mode,
            Path dev10ClassesDir
    ) throws Exception {
        Objects.requireNonNull(scenario);
        Objects.requireNonNull(policy);
        Objects.requireNonNull(mode);

        List<ActionState> actionStates = new ArrayList<>(scenario.actions().size());
        for (ActionSpec spec : scenario.actions()) {
            actionStates.add(new ActionState(spec));
        }

        PolicyDriver driver = createDriver(policy, actionStates, dev10ClassesDir);
        try {
            double[] observedMs = new double[scenario.windows()];
            int activeWindows = 0;
            double cumulativeQualityCost = 0.0D;
            int compatibilityViolations = 0;
            int protectedViolations = 0;
            long totalDecisionNanos = 0L;
            long totalAllocBytes = 0L;
            boolean allocSupported = isThreadAllocSupported();

            long now = 10_000_000_000L;
            for (int t = 0; t < scenario.windows(); t++) {
                boolean shaders = scenario.shadersActive()[t];
                boolean protectTriggered = scenario.protectActionAtWindow() >= 0 && t >= scenario.protectActionAtWindow();
                for (ActionState st : actionStates) {
                    st.shadersActive = shaders;
                    st.userProtected = protectTriggered && st.spec.id().equals(scenario.protectedActionId());
                }

                double rawMs = scenario.baselineMs()[t];
                double effectiveMs = rawMs;
                if (mode == ExecutionMode.CLOSED_LOOP_SIMULATION) {
                    for (ActionState st : actionStates) {
                        if (st.active) {
                            effectiveMs -= st.spec.assumedBenefitMs();
                        }
                    }
                    effectiveMs = Math.max(1.0D, effectiveMs);
                }
                observedMs[t] = effectiveMs;

                long startNanos = now - 1_500_000_000L;
                long allocBefore = allocSupported ? currentThreadAllocatedBytes() : -1L;
                long t0 = System.nanoTime();
                driver.step(
                        t,
                        effectiveMs,
                        scenario.motionWeight()[t],
                        scenario.gc()[t],
                        scenario.transition()[t],
                        shaders,
                        startNanos,
                        now
                );
                long t1 = System.nanoTime();
                long allocAfter = allocSupported ? currentThreadAllocatedBytes() : -1L;
                totalDecisionNanos += (t1 - t0);
                if (allocSupported && allocBefore >= 0 && allocAfter >= allocBefore) {
                    totalAllocBytes += (allocAfter - allocBefore);
                }

                boolean anyActive = false;
                for (ActionState st : actionStates) {
                    if (st.active) {
                        anyActive = true;
                        cumulativeQualityCost += st.spec.qualityCost();
                        if (shaders && st.spec.shaderRestricted()) {
                            compatibilityViolations++;
                        }
                        if (st.userProtected) {
                            protectedViolations++;
                        }
                    }
                }
                if (anyActive) {
                    activeWindows++;
                }
                now += 2 * SECOND_NANOS;
            }

            Set<String> selected = new LinkedHashSet<>();
            int applies = 0;
            int rollbacks = 0;
            int oscillations = 0;
            boolean rollbackClean = true;
            for (ActionState st : actionStates) {
                if (st.applyCount > 0) {
                    selected.add(st.spec.id());
                }
                applies += st.applyCount;
                rollbacks += st.rollbackCount;
                oscillations += st.oscillationCount;
                if (st.active && !st.permitted()) {
                    rollbackClean = false;
                }
            }
            if (scenario.name().equals("quality_restoration") || scenario.name().equals("sudden_workload_change")) {
                for (ActionState st : actionStates) {
                    if (st.active) {
                        rollbackClean = false;
                    }
                }
            }

            double[] sorted = observedMs.clone();
            Arrays.sort(sorted);
            double mean = Arrays.stream(observedMs).average().orElse(0.0D);
            double p95 = sorted[Math.min(sorted.length - 1, (int) Math.floor(sorted.length * 0.95D))];
            double freq = ((applies + rollbacks) * 100.0D) / scenario.windows();
            double latencyMicros = (totalDecisionNanos / 1000.0D) / scenario.windows();
            double allocPerDecision = allocSupported ? ((double) totalAllocBytes / scenario.windows()) : -1.0D;

            return new RunMetrics(
                    mode,
                    policy,
                    scenario.name(),
                    List.copyOf(selected),
                    applies,
                    rollbacks,
                    freq,
                    oscillations,
                    rollbackClean,
                    compatibilityViolations,
                    protectedViolations,
                    latencyMicros,
                    allocPerDecision,
                    cumulativeQualityCost,
                    mean,
                    p95,
                    activeWindows
            );
        } finally {
            driver.close();
        }
    }

    private static PolicyDriver createDriver(Policy policy, List<ActionState> states, Path dev10ClassesDir) throws Exception {
        return switch (policy) {
            case NONE -> new NoneDriver();
            case THRESHOLD -> new ThresholdDriver(states);
            case DEV10_ACTUAL -> new Dev10ActualDriver(states, dev10ClassesDir);
            case DEV12_ACTUAL -> new Dev12ActualDriver(states);
        };
    }

    private static final class ActionState {
        final ActionSpec spec;
        boolean active;
        boolean shadersActive;
        boolean userProtected;
        int applyCount;
        int rollbackCount;
        int oscillationCount;
        int lastApplyWindow = -100;
        int lastRollbackWindow = -100;
        int currentWindow;

        ActionState(ActionSpec spec) {
            this.spec = spec;
        }

        boolean permitted() {
            return !userProtected && (!spec.shaderRestricted() || !shadersActive);
        }

        boolean apply() {
            if (!permitted() || !spec.applySucceeds()) {
                return false;
            }
            if (!active) {
                active = true;
                applyCount++;
                if (currentWindow - lastRollbackWindow <= 4) {
                    oscillationCount++;
                }
                lastApplyWindow = currentWindow;
            }
            return true;
        }

        void rollback() {
            if (active) {
                active = false;
                rollbackCount++;
                if (currentWindow - lastApplyWindow <= 4) {
                    oscillationCount++;
                }
                lastRollbackWindow = currentWindow;
            }
        }
    }

    private interface PolicyDriver extends AutoCloseable {
        void step(int windowIndex, double frameMs, double motionWeight, boolean gc, boolean transition,
                  boolean shadersActive, long startNanos, long nowNanos) throws Exception;

        @Override
        default void close() throws Exception { }
    }

    private static final class NoneDriver implements PolicyDriver {
        @Override
        public void step(int windowIndex, double frameMs, double motionWeight, boolean gc, boolean transition,
                         boolean shadersActive, long startNanos, long nowNanos) {
            // No adaptation.
        }
    }

    private static final class ThresholdDriver implements PolicyDriver {
        private final List<ActionState> actions;
        private int recoveryStreak;

        ThresholdDriver(List<ActionState> actions) {
            this.actions = actions;
        }

        @Override
        public void step(int windowIndex, double frameMs, double motionWeight, boolean gc, boolean transition,
                         boolean shadersActive, long startNanos, long nowNanos) {
            for (ActionState st : actions) {
                st.currentWindow = windowIndex;
                if (st.active && !st.permitted()) {
                    st.rollback();
                }
            }
            if (frameMs > TARGET_MS * 1.15D) {
                recoveryStreak = 0;
                for (ActionState st : actions) {
                    if (!st.active && st.permitted() && !hasActiveConflict(st)) {
                        st.apply();
                        break;
                    }
                }
            } else if (frameMs < TARGET_MS * 0.85D) {
                recoveryStreak++;
                if (recoveryStreak >= 2) {
                    for (int i = actions.size() - 1; i >= 0; i--) {
                        if (actions.get(i).active) {
                            actions.get(i).rollback();
                            break;
                        }
                    }
                    recoveryStreak = 0;
                }
            } else {
                recoveryStreak = 0;
            }
        }

        private boolean hasActiveConflict(ActionState candidate) {
            for (ActionState st : actions) {
                if (st.active && st.spec.conflictGroup().equals(candidate.spec.conflictGroup())) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final class Dev12ActualDriver implements PolicyDriver {
        private final List<ActionState> states;
        private final FeaturePipeline pipeline = new FeaturePipeline(256);
        private final FrameForecaster forecaster = new FrameForecaster();
        private final AdaptiveController controller;

        Dev12ActualDriver(List<ActionState> states) {
            this.states = states;
            List<AdaptiveController.Action> controllerActions = new ArrayList<>(states.size());
            for (ActionState st : states) {
                controllerActions.add(new AdaptiveController.Action() {
                    @Override public String id() { return st.spec.id(); }
                    @Override public boolean permitted() { return st.permitted(); }
                    @Override public boolean apply() { return st.apply(); }
                    @Override public void rollback() { st.rollback(); }
                    @Override public String conflictGroup() { return st.spec.conflictGroup(); }
                    @Override public double qualityCost() { return st.spec.qualityCost(); }
                    @Override public double switchingCost() { return st.spec.switchingCost(); }
                    @Override public int levelRank() { return st.spec.levelRank(); }
                });
            }
            this.controller = new AdaptiveController(controllerActions, TARGET_MS, PerformanceProfile.BALANCED);
            this.controller.setSettlingNanos(2 * SECOND_NANOS);
            this.controller.setForecaster(forecaster);
        }

        @Override
        public void step(int windowIndex, double frameMs, double motionWeight, boolean gc, boolean transition,
                         boolean shadersActive, long startNanos, long nowNanos) {
            for (ActionState st : states) {
                st.currentWindow = windowIndex;
            }
            controller.revalidatePermissions(nowNanos);
            forecaster.observe(frameMs);
            pipeline.recordFrame(frameMs);
            double[] features = pipeline.extractMutable(
                    frameMs, frameMs, 40, 10, 1.0D - motionWeight, 0.5D, 0L, shadersActive, 0.85D
            ).normalizedVector();
            double predicted = forecaster.forecast().millis();
            AdaptiveController.Window w = AdaptiveController.Window.movementAware(
                    "replay_ctx", frameMs, SAMPLES_PER_WINDOW, startNanos, nowNanos,
                    motionWeight, gc, transition, false, frameMs, frameMs, 0.0D, predicted
            );
            controller.tick(w, features, nowNanos);
        }
    }

    /**
     * Loads and executes the exact unmodified dev.10 (commit {@code a618453}) bytecode from {@code build/dev10-classes}
     * using a child-first {@link URLClassLoader}.
     */
    private static final class Dev10ActualDriver implements PolicyDriver {
        private final List<ActionState> states;
        private final URLClassLoader loader;
        private final Object pipeline;
        private final Object forecaster;
        private final Object controller;
        private final Method mForecasterObserve;
        private final Method mForecasterForecast;
        private final Method mForecastMillis;
        private final Method mPipelineRecord;
        private final Method mPipelineExtractMutable;
        private final Method mMutableFeaturesVector;
        private final Method mWindowMovementAware;
        private final Method mControllerTick;

        Dev10ActualDriver(List<ActionState> states, Path dev10ClassesDir) throws Exception {
            this.states = states;
            if (!Files.isDirectory(dev10ClassesDir)) {
                throw new IllegalStateException("Missing compiled dev.10 classes directory: " + dev10ClassesDir.toAbsolutePath());
            }
            this.loader = new ChildFirstDev10ClassLoader(new URL[]{dev10ClassesDir.toUri().toURL()}, FourPolicyReplayLab.class.getClassLoader());

            Class<?> clsAction = Class.forName("com.soumyajit.compilium.caie.AdaptiveController$Action", true, loader);
            Class<?> clsController = Class.forName("com.soumyajit.compilium.caie.AdaptiveController", true, loader);
            Class<?> clsForecaster = Class.forName("com.soumyajit.compilium.caie.FrameForecaster", true, loader);
            Class<?> clsPipeline = Class.forName("com.soumyajit.compilium.caie.FeaturePipeline", true, loader);
            Class<?> clsMutable = Class.forName("com.soumyajit.compilium.caie.FeaturePipeline$MutableFeatures", true, loader);
            Class<?> clsWindow = Class.forName("com.soumyajit.compilium.caie.AdaptiveController$Window", true, loader);
            @SuppressWarnings({"unchecked", "rawtypes"})
            Class<? extends Enum> clsProfile = (Class<? extends Enum>) Class.forName("com.soumyajit.compilium.config.PerformanceProfile", true, loader);

            List<Object> proxyActions = new ArrayList<>(states.size());
            for (ActionState st : states) {
                InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> st.spec.id();
                    case "permitted" -> st.permitted();
                    case "apply" -> st.apply();
                    case "rollback" -> { st.rollback(); yield null; }
                    case "conflictGroup" -> st.spec.conflictGroup();
                    case "qualityCost" -> st.spec.qualityCost();
                    case "switchingCost" -> st.spec.switchingCost();
                    case "levelRank" -> st.spec.levelRank();
                    default -> throw new UnsupportedOperationException("Unexpected Action method: " + method.getName());
                };
                proxyActions.add(Proxy.newProxyInstance(loader, new Class<?>[]{clsAction}, handler));
            }

            Object balancedProfile = Enum.valueOf(clsProfile, "BALANCED");
            Constructor<?> ctorCtrl = clsController.getConstructor(List.class, double.class, clsProfile);
            this.controller = ctorCtrl.newInstance(proxyActions, TARGET_MS, balancedProfile);
            this.forecaster = clsForecaster.getConstructor().newInstance();
            this.pipeline = clsPipeline.getConstructor(int.class).newInstance(256);
            clsController.getMethod("setForecaster", clsForecaster).invoke(controller, forecaster);

            this.mForecasterObserve = clsForecaster.getMethod("observe", double.class);
            this.mForecasterForecast = clsForecaster.getMethod("forecast");
            Class<?> clsForecast = Class.forName("com.soumyajit.compilium.caie.FrameForecaster$Forecast", true, loader);
            this.mForecastMillis = clsForecast.getMethod("millis");
            this.mPipelineRecord = clsPipeline.getMethod("recordFrame", double.class);
            this.mPipelineExtractMutable = clsPipeline.getMethod(
                    "extractMutable", double.class, double.class, int.class, int.class,
                    double.class, double.class, long.class, boolean.class, double.class
            );
            this.mMutableFeaturesVector = clsMutable.getMethod("normalizedVector");
            this.mWindowMovementAware = clsWindow.getMethod(
                    "movementAware", String.class, double.class, int.class, long.class, long.class,
                    double.class, boolean.class, boolean.class, boolean.class,
                    double.class, double.class, double.class, double.class
            );
            this.mControllerTick = clsController.getMethod("tick", clsWindow, double[].class, long.class);
        }

        @Override
        public void step(int windowIndex, double frameMs, double motionWeight, boolean gc, boolean transition,
                         boolean shadersActive, long startNanos, long nowNanos) throws Exception {
            for (ActionState st : states) {
                st.currentWindow = windowIndex;
            }
            mForecasterObserve.invoke(forecaster, frameMs);
            mPipelineRecord.invoke(pipeline, frameMs);
            Object mutable = mPipelineExtractMutable.invoke(
                    pipeline, frameMs, frameMs, 40, 10, 1.0D - motionWeight, 0.5D, 0L, shadersActive, 0.85D
            );
            double[] features = (double[]) mMutableFeaturesVector.invoke(mutable);
            Object forecast = mForecasterForecast.invoke(forecaster);
            double predicted = (double) mForecastMillis.invoke(forecast);
            Object w = mWindowMovementAware.invoke(
                    null, "replay_ctx", frameMs, SAMPLES_PER_WINDOW, startNanos, nowNanos,
                    motionWeight, gc, transition, false, frameMs, frameMs, 0.0D, predicted
            );
            mControllerTick.invoke(controller, w, features, nowNanos);
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }
    }

    private static final class ChildFirstDev10ClassLoader extends URLClassLoader {
        ChildFirstDev10ClassLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    return loaded;
                }
                if (name.startsWith("com.soumyajit.compilium.caie.")
                        || name.equals("com.soumyajit.compilium.config.PerformanceProfile")
                        || name.equals("com.soumyajit.compilium.optimization.CoalescingMaintenanceWorker")) {
                    try {
                        Class<?> c = findClass(name);
                        if (resolve) {
                            resolveClass(c);
                        }
                        return c;
                    } catch (ClassNotFoundException ignored) {
                        // Fall through to parent.
                    }
                }
                return super.loadClass(name, resolve);
            }
        }
    }

    private static boolean isThreadAllocSupported() {
        try {
            var bean = ManagementFactory.getThreadMXBean();
            if (bean instanceof com.sun.management.ThreadMXBean sunBean) {
                return sunBean.isThreadAllocatedMemorySupported() && sunBean.isThreadAllocatedMemoryEnabled();
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static long currentThreadAllocatedBytes() {
        try {
            var bean = ManagementFactory.getThreadMXBean();
            if (bean instanceof com.sun.management.ThreadMXBean sunBean) {
                return sunBean.getCurrentThreadAllocatedBytes();
            }
        } catch (Throwable ignored) {
        }
        return -1L;
    }

    public static String toJson(ReplayReport report) {
        StringBuilder sb = new StringBuilder(8192);
        sb.append("{\n");
        sb.append("  \"schemaVersion\": 1,\n");
        sb.append("  \"dev10Commit\": \"").append(escape(report.dev10Commit())).append("\",\n");
        sb.append("  \"closedLoopResults\": ");
        appendMetricsArray(sb, report.closedLoopResults());
        sb.append(",\n");
        sb.append("  \"openLoopResults\": ");
        appendMetricsArray(sb, report.openLoopResults());
        sb.append("\n}\n");
        return sb.toString();
    }

    private static void appendMetricsArray(StringBuilder sb, List<RunMetrics> list) {
        sb.append("[\n");
        for (int i = 0; i < list.size(); i++) {
            RunMetrics m = list.get(i);
            sb.append("    {\n");
            sb.append("      \"mode\": \"").append(m.mode().name()).append("\",\n");
            sb.append("      \"policy\": \"").append(m.policy().name()).append("\",\n");
            sb.append("      \"scenario\": \"").append(escape(m.scenario())).append("\",\n");
            sb.append("      \"selectedActions\": [");
            for (int j = 0; j < m.selectedActions().size(); j++) {
                if (j > 0) sb.append(", ");
                sb.append("\"").append(escape(m.selectedActions().get(j))).append("\"");
            }
            sb.append("],\n");
            sb.append("      \"totalApplyCount\": ").append(m.totalApplyCount()).append(",\n");
            sb.append("      \"totalRollbackCount\": ").append(m.totalRollbackCount()).append(",\n");
            sb.append("      \"actionFrequencyPer100Windows\": ").append(fmt(m.actionFrequencyPer100Windows())).append(",\n");
            sb.append("      \"oscillationCount\": ").append(m.oscillationCount()).append(",\n");
            sb.append("      \"rollbackCorrectness\": ").append(m.rollbackCorrectness()).append(",\n");
            sb.append("      \"compatibilityViolations\": ").append(m.compatibilityViolations()).append(",\n");
            sb.append("      \"protectedSettingViolations\": ").append(m.protectedSettingViolations()).append(",\n");
            sb.append("      \"decisionLatencyMicros\": ").append(fmt(m.decisionLatencyMicros())).append(",\n");
            sb.append("      \"allocationBytesPerDecision\": ").append(fmt(m.allocationBytesPerDecision())).append(",\n");
            sb.append("      \"cumulativeQualityCost\": ").append(fmt(m.cumulativeQualityCost())).append(",\n");
            sb.append("      \"meanMs\": ").append(fmt(m.meanMs())).append(",\n");
            sb.append("      \"p95Ms\": ").append(fmt(m.p95Ms())).append(",\n");
            sb.append("      \"activeWindows\": ").append(m.activeWindows()).append("\n");
            sb.append("    }").append(i + 1 < list.size() ? "," : "").append("\n");
        }
        sb.append("  ]");
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public static void writeJson(ReplayReport report, Path outFile) throws IOException {
        if (outFile.getParent() != null) {
            Files.createDirectories(outFile.getParent());
        }
        Files.writeString(outFile, toJson(report), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        Path dev10Dir = resolveDev10ClassesDir();
        ReplayReport report = runAll(dev10Dir);
        Path out = Path.of("build", "replay-results-dev12.json");
        writeJson(report, out);

        System.out.println("=== Compilium Four-Policy Replay (Closed-Loop Simulation) ===");
        System.out.printf(Locale.ROOT, "%-24s %-13s %7s %7s %5s %6s %6s %7s %8s%n",
                "Scenario", "Policy", "MeanMs", "P95Ms", "App", "Compat", "Prot", "Osc", "QualCost");
        for (RunMetrics m : report.closedLoopResults()) {
            System.out.printf(Locale.ROOT, "%-24s %-13s %7.2f %7.2f %5d %6d %6d %7d %8.2f%n",
                    m.scenario(), m.policy(), m.meanMs(), m.p95Ms(), m.totalApplyCount(),
                    m.compatibilityViolations(), m.protectedSettingViolations(),
                    m.oscillationCount(), m.cumulativeQualityCost());
        }
        System.out.println("Exported JSON report to: " + out.toAbsolutePath());
    }
}
