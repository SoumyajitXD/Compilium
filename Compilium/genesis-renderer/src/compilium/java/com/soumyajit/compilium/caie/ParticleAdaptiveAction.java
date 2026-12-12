package com.soumyajit.compilium.caie;

/** Reversible, client-thread-confined ambient particle intervention with four bounded levels. */
public final class ParticleAdaptiveAction implements AdaptiveController.Action {
    public interface Runtime {
        boolean authorized();
        boolean pressure();
        int baselineBudget();
        int minimumBudget();
        long settingsVersion();
        void applyTemporaryBudget(int budget);
        void clearTemporaryBudget();
    }

    public enum Level {
        GENTLE("ambient_particle_budget_gentle", 8, 1, 0.15),
        STANDARD("ambient_particle_budget", 4, 1, 0.30),
        MODERATE("ambient_particle_budget_moderate", 8, 3, 0.45),
        FIRM("ambient_particle_budget_firm", 2, 1, 0.60);

        private final String id;
        private final int denominator;
        private final int numerator;
        private final double qualityCost;

        Level(String id, int denominator, int numerator, double qualityCost) {
            this.id = id;
            this.denominator = denominator;
            this.numerator = numerator;
            this.qualityCost = qualityCost;
        }

        public String id() { return id; }
        public double qualityCost() { return qualityCost; }
    }

    private final Runtime runtime;
    private final Level level;
    private boolean active;
    private long version;

    public ParticleAdaptiveAction(Runtime runtime) { this(runtime, Level.STANDARD); }

    public ParticleAdaptiveAction(Runtime runtime, Level level) {
        this.runtime = java.util.Objects.requireNonNull(runtime);
        this.level = java.util.Objects.requireNonNull(level);
    }

    @Override
    public String id() { return level.id(); }

    public Level level() { return level; }

    @Override
    public String conflictGroup() { return "particles"; }

    @Override
    public double qualityCost() { return level.qualityCost(); }

    @Override
    public double switchingCost() { return 0.03; }

    @Override
    public int levelRank() { return level.ordinal() + 1; }

    @Override
    public boolean permitted() {
        return runtime.authorized() && (active ? runtime.settingsVersion() == version : runtime.pressure())
                && runtime.baselineBudget() > runtime.minimumBudget();
    }

    @Override
    public boolean apply() {
        if (!permitted() || active) return false;
        int baseline = runtime.baselineBudget();
        int minimum = runtime.minimumBudget();
        int reduction = Math.max(1, (baseline * level.numerator) / level.denominator);
        int budget = Math.max(minimum, baseline - reduction);
        if (budget >= baseline) return false;
        version = runtime.settingsVersion();
        active = true;
        runtime.applyTemporaryBudget(budget);
        return true;
    }

    @Override
    public void rollback() {
        if (active) runtime.clearTemporaryBudget();
        active = false;
    }
}
