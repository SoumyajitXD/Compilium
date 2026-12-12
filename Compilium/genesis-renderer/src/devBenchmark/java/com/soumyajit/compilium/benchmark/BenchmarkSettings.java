package com.soumyajit.compilium.benchmark;

/** Explicit JVM-property gate; absent in normal gameplay. */
public final class BenchmarkSettings {
    public static final boolean ENABLED = Boolean.getBoolean("compilium.benchmark");
    /**
     * Benchmark-only master gate for the Compilium render optimisations under test. The
     * benchmark recorder remains enabled in both states, so A/B runs differ only in
     * whether Compilium can reject render work.
     */
    public static final boolean OPTIMIZATIONS_ENABLED = Boolean.parseBoolean(
        System.getProperty("compilium.benchmark.optimizations", "true"));
    /** Prevents a dedicated-server connection or menu state from yielding a singleplayer result. */
    public static final boolean REQUIRE_INTEGRATED_SERVER = Boolean.getBoolean("compilium.benchmark.requireIntegratedServer");
    public static final String WORLD_FOLDER = System.getProperty("compilium.benchmark.worldFolder", "");
    public static final String SCENARIO = System.getProperty("compilium.benchmark.scenario", "unprovisioned-client-render-window");
    public static final BenchmarkWindow WINDOW = BenchmarkWindow.fromProperties(
        Integer.getInteger("compilium.benchmark.warmupTicks", BenchmarkWindow.DEFAULT_WARMUP_TICKS),
        Integer.getInteger("compilium.benchmark.measurementTicks", BenchmarkWindow.DEFAULT_MEASUREMENT_TICKS)
    );
    private BenchmarkSettings() { }
}
