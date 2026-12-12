package com.soumyajit.compilium.caie;

import java.util.Objects;

/**
 * Reversible adaptive controller for vanilla entity ground shadows via {@code EntityShadowOptimizer}.
 * Disabled when Oculus shaders are active (which use shader shadow maps).
 */
public final class EntityShadowAdaptiveAction implements AdaptiveController.Action {
    public interface Runtime {
        boolean authorized();
        boolean compatible();
        boolean entityPressure();
        boolean shadowsEnabledInOptions();
        void setTemporaryShadowsDisabled(boolean disabled);
        boolean isTemporaryShadowsDisabled();
    }

    private final Runtime runtime;
    private boolean active;

    public EntityShadowAdaptiveAction(Runtime runtime) {
        this.runtime = Objects.requireNonNull(runtime);
    }

    @Override
    public String id() { return "entity_shadows_off"; }

    @Override
    public String conflictGroup() { return "entity_shadows"; }

    @Override
    public double qualityCost() { return 0.20; }

    @Override
    public double switchingCost() { return 0.04; }

    @Override
    public int levelRank() { return 1; }

    @Override
    public boolean permitted() {
        if (!runtime.authorized() || !runtime.compatible()) {
            return false;
        }
        if (active) {
            // Yield if the user disabled entity shadows in Options or another source cleared our temporary override.
            return runtime.shadowsEnabledInOptions() && runtime.isTemporaryShadowsDisabled();
        }
        return runtime.entityPressure() && runtime.shadowsEnabledInOptions();
    }

    @Override
    public boolean apply() {
        if (!permitted() || active) return false;
        if (!runtime.shadowsEnabledInOptions()) return false;
        active = true;
        runtime.setTemporaryShadowsDisabled(true);
        return true;
    }

    @Override
    public void rollback() {
        if (active) {
            if (runtime.isTemporaryShadowsDisabled()) {
                runtime.setTemporaryShadowsDisabled(false);
            }
            active = false;
        }
    }
}
