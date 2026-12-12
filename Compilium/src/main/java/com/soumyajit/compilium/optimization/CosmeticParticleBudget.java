package com.soumyajit.compilium.optimization;

/** A fixed per-tick admission budget. Confined to the particle engine's client thread. */
public final class CosmeticParticleBudget {
    private int admitted;

    public void reset() { admitted = 0; }

    /** Non-allowlisted effects and disabled controls never consume the budget. */
    public boolean shouldSuppress(boolean enabled, boolean allowlisted, int limit) {
        if (!enabled || !allowlisted) return false;
        if (admitted >= Math.max(0, limit)) return true;
        admitted++;
        return false;
    }
}
