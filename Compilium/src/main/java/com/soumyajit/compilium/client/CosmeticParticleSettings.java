package com.soumyajit.compilium.client;

import com.soumyajit.compilium.config.CompiliumConfig;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;

/** Client-thread state. Temporary adaptive limits never write the user's config. */
public final class CosmeticParticleSettings {
    public static volatile boolean enabled;
    public static volatile int budget = 128;
    public static volatile boolean adaptiveAuthorized;
    public static volatile int minimumBudget = 64;
    private static volatile int temporaryBudget = -1;
    private static volatile long version;
    private static long attempts, admitted, rejected;
    private CosmeticParticleSettings() { }
    public static void onConfigEvent(ModConfigEvent event) {
        if (event.getConfig().getType() != ModConfig.Type.CLIENT || event.getConfig().getSpec() != CompiliumConfig.SPEC) return;
        if (event instanceof ModConfigEvent.Unloading) {
            enabled = false; adaptiveAuthorized = false; temporaryBudget = -1; version++; return;
        }
        refresh();
    }
    public static void refresh() {
        int nextBudget = CompiliumConfig.COSMETIC_PARTICLE_BUDGET.get();
        boolean nextEnabled = CompiliumConfig.COSMETIC_PARTICLE_LIMIT.get();
        boolean nextAdaptive = CompiliumConfig.ALLOW_ADAPTIVE_PARTICLES.get();
        int nextMinimum = CompiliumConfig.MIN_ADAPTIVE_PARTICLE_BUDGET.get();
        if (budget != nextBudget || enabled != nextEnabled || adaptiveAuthorized != nextAdaptive || minimumBudget != nextMinimum) {
            version++; temporaryBudget = -1;
        }
        budget = nextBudget; enabled = nextEnabled; adaptiveAuthorized = nextAdaptive; minimumBudget = nextMinimum;
    }
    public static boolean observing() { return enabled || adaptiveAuthorized || temporaryBudget >= 0; }
    public static boolean limiting() { return enabled || temporaryBudget >= 0; }
    public static int effectiveBudget() { return temporaryBudget >= 0 ? temporaryBudget : budget; }
    public static void setTemporaryBudget(int value) { temporaryBudget = Math.max(0, value); }
    public static void clearTemporaryBudget() { temporaryBudget = -1; }
    public static long version() { return version; }
    public static void record(boolean suppressed) { attempts++; if (suppressed) rejected++; else admitted++; }
    public record Counts(long attempts, long admitted, long rejected) { }
    public static Counts counts() { return new Counts(attempts, admitted, rejected); }
}

