package com.soumyajit.compilium.client;

import com.soumyajit.compilium.config.CompiliumConfig;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;

/** Client-thread state. Temporary adaptive limits never write the user's config. */
public final class CosmeticParticleSettings {
    public static volatile boolean enabled;
    public static volatile int budget = 128;
    public static volatile boolean adaptiveAuthorized;
    public static volatile int minimumBudget = 64;
    public static volatile boolean weatherParticlesEnabled = true;
    public static volatile boolean ambientParticlesEnabled = true;
    public static volatile boolean smokeParticlesEnabled = true;
    public static volatile boolean explosionParticlesEnabled = true;
    public static volatile boolean potionParticlesEnabled = true;
    public static volatile boolean fireworkParticlesEnabled = true;
    public static volatile boolean portalParticlesEnabled = true;
    public static volatile int particleDistanceCap = 0;
    private static volatile int temporaryBudget = -1;
    private static volatile long version;
    private static long attempts, admitted, rejected;
    private CosmeticParticleSettings() { }
    public static void onConfigEvent(ModConfigEvent event) {
        if (event.getConfig().getType() != ModConfig.Type.CLIENT || event.getConfig().getSpec() != CompiliumConfig.SPEC) return;
        if (event instanceof ModConfigEvent.Unloading) {
            return;
        }
        refresh();
    }
    public static void refresh() {
        refresh(CompiliumConfigService.effectiveOrDefaults());
    }
    public static void refresh(CompiliumConfigSnapshot snap) {
        int nextBudget = snap.cosmeticParticleBudget();
        boolean nextEnabled = snap.cosmeticParticleLimit();
        boolean nextAdaptive = snap.allowAdaptiveParticles();
        int nextMinimum = snap.minAdaptiveParticleBudget();
        weatherParticlesEnabled = snap.weatherParticlesEnabled();
        ambientParticlesEnabled = snap.ambientParticlesEnabled();
        smokeParticlesEnabled = snap.smokeParticlesEnabled();
        explosionParticlesEnabled = snap.explosionParticlesEnabled();
        potionParticlesEnabled = snap.potionParticlesEnabled();
        fireworkParticlesEnabled = snap.fireworkParticlesEnabled();
        portalParticlesEnabled = snap.portalParticlesEnabled();
        particleDistanceCap = snap.particleDistanceCap();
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

