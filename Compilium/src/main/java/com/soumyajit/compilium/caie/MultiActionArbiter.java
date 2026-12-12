package com.soumyajit.compilium.caie;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Multi-action arbiter preventing controller oscillation and conflicting interventions.
 * Enforces conflict-group exclusivity (only one level per category active at a time)
 * and isolated single-variable experimental trials for clean outcome attribution.
 */
public final class MultiActionArbiter {
    public record Descriptor(
            String actionId,
            String conflictGroup,
            int levelRank,
            double qualityCost,
            AdaptiveController.Action action
    ) { }

    public record OwnershipToken(
            String actionId,
            String conflictGroup,
            long generation,
            long issuedAtNanos
    ) { }

    private final Map<String, Descriptor> registry = new LinkedHashMap<>();
    private final Map<String, Descriptor> activeByGroup = new LinkedHashMap<>();
    private final Map<String, OwnershipToken> activeTokensByGroup = new LinkedHashMap<>();
    private List<Descriptor> cachedActiveDescriptors = List.of();
    private String trialActionId;
    private long nextGeneration = 1L;

    public void register(Descriptor descriptor) {
        Objects.requireNonNull(descriptor);
        registry.put(descriptor.actionId(), descriptor);
    }

    public List<Descriptor> allDescriptors() {
        return List.copyOf(registry.values());
    }

    public boolean isGroupActive(String conflictGroup) {
        return activeByGroup.containsKey(conflictGroup);
    }

    public boolean isTrialInProgress() {
        return trialActionId != null;
    }

    public String trialActionId() {
        return trialActionId;
    }

    public double activeQualityBudgetUsed() {
        double sum = 0.0;
        for (Descriptor d : activeByGroup.values()) {
            sum += d.qualityCost();
        }
        return sum;
    }

    public int activeCount() {
        return activeByGroup.size();
    }

    /**
     * Returns the diminishing-returns interaction multiplier for stacking another action.
     * When no actions are active ({@code activeCount == 0}), returns {@code 1.0}.
     */
    public double interactionPenaltyFactor() {
        int active = activeByGroup.size();
        return active == 0 ? 1.0 : 1.0 / QualityRewardModel.computeDiminishingFactor(active + 1);
    }

    /**
     * Checks if {@code actionId} can be trialed without violating conflict-group exclusivity,
     * quality budget (including diminishing-returns interaction penalty when stacking),
     * or isolated-trial attribution rules.
     */
    public boolean canTrial(String actionId, double maxQualityBudget) {
        if (trialActionId != null) {
            return false;
        }
        Descriptor d = registry.get(actionId);
        if (d == null || !d.action().permitted()) {
            return false;
        }
        if (activeByGroup.containsKey(d.conflictGroup())) {
            return false;
        }
        double effectiveCost = d.qualityCost() * interactionPenaltyFactor();
        return activeQualityBudgetUsed() + effectiveCost <= maxQualityBudget + 1e-6;
    }

    public boolean beginTrial(String actionId, double maxQualityBudget) {
        return beginTrial(actionId, maxQualityBudget, 0L);
    }

    public boolean beginTrial(String actionId, double maxQualityBudget, long nowNanos) {
        if (!canTrial(actionId, maxQualityBudget)) {
            return false;
        }
        Descriptor d = registry.get(actionId);
        // Claim ownership before invoking external code: even a false return or an
        // exception may follow a partial mutation. Keep ownership if cleanup fails.
        activeByGroup.put(d.conflictGroup(), d);
        activeTokensByGroup.put(d.conflictGroup(),
                new OwnershipToken(d.actionId(), d.conflictGroup(), nextGeneration++, nowNanos));
        refreshActiveCache();
        trialActionId = actionId;
        try {
            if (d.action().apply()) return true;
        } catch (RuntimeException ex) {
            try { rollbackGroup(d.conflictGroup()); }
            catch (RuntimeException cleanup) { ex.addSuppressed(cleanup); }
            throw ex;
        }
        rollbackGroup(d.conflictGroup());
        return false;
    }

    public List<Descriptor> activeDescriptors() {
        return cachedActiveDescriptors;
    }

    public boolean hasActiveActions() {
        return !activeByGroup.isEmpty();
    }

    /**
     * Returns the active descriptor with the highest quality cost (breaking ties by higher levelRank),
     * or {@code null} if no actions are active.
     */
    public Descriptor highestQualityCostActive() {
        Descriptor highest = null;
        for (Descriptor d : activeByGroup.values()) {
            if (highest == null
                    || d.qualityCost() > highest.qualityCost()
                    || (d.qualityCost() == highest.qualityCost() && d.levelRank() > highest.levelRank())) {
                highest = d;
            }
        }
        return highest;
    }

    /**
     * Rolls back a single active conflict group without disturbing other compatible active actions.
     */
    public boolean rollbackGroup(String conflictGroup) {
        if (conflictGroup == null) {
            return false;
        }
        Descriptor d = activeByGroup.get(conflictGroup);
        if (d == null) {
            return false;
        }
        // A failed rollback must remain visible and retryable.
        d.action().rollback();
        activeByGroup.remove(conflictGroup);
        activeTokensByGroup.remove(conflictGroup);
        refreshActiveCache();
        if (d.actionId().equals(trialActionId)) {
            trialActionId = null;
        }
        return true;
    }

    public boolean isActionActive(String actionId) {
        if (actionId == null) {
            return false;
        }
        for (Descriptor d : activeByGroup.values()) {
            if (d.actionId().equals(actionId)) {
                return true;
            }
        }
        return false;
    }

    public void retainTrial() {
        trialActionId = null;
    }

    public void rollbackTrial() {
        if (trialActionId == null) return;
        Descriptor d = registry.get(trialActionId);
        if (d != null) rollbackGroup(d.conflictGroup());
    }

    /** Rolls back all active actions in LIFO order, retaining failed ownership for retry. */
    public void rollbackAll() {
        List<Descriptor> active = new ArrayList<>(activeByGroup.values());
        RuntimeException failure = null;
        for (int i = active.size() - 1; i >= 0; i--) {
            try { rollbackGroup(active.get(i).conflictGroup()); }
            catch (RuntimeException ex) {
                if (failure == null) failure = ex; else failure.addSuppressed(ex);
            }
        }
        if (failure != null) throw failure;
    }

    public List<OwnershipToken> activeTokens() {
        return activeTokensByGroup.isEmpty() ? List.of() : List.copyOf(activeTokensByGroup.values());
    }

    public OwnershipToken tokenFor(String actionId) {
        if (actionId == null) return null;
        for (OwnershipToken token : activeTokensByGroup.values()) {
            if (token.actionId().equals(actionId)) {
                return token;
            }
        }
        return null;
    }

    public long currentGeneration() {
        return nextGeneration - 1L;
    }

    private void refreshActiveCache() {
        cachedActiveDescriptors = activeByGroup.isEmpty() ? List.of() : List.copyOf(activeByGroup.values());
    }
}
