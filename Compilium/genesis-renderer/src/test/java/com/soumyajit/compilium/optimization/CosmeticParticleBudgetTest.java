package com.soumyajit.compilium.optimization;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CosmeticParticleBudgetTest {
    @Test void onlyAuthorizedAllowlistedEffectsConsumeBudget() {
        CosmeticParticleBudget budget = new CosmeticParticleBudget();
        assertFalse(budget.shouldSuppress(false, true, 1));
        assertFalse(budget.shouldSuppress(true, false, 1));
        assertFalse(budget.shouldSuppress(true, true, 1));
        assertTrue(budget.shouldSuppress(true, true, 1));
        assertFalse(budget.shouldSuppress(true, false, 1));
        budget.reset();
        assertFalse(budget.shouldSuppress(true, true, 1));
    }
    @Test void zeroBudgetSuppressesOnlyAllowlistedEffects() {
        CosmeticParticleBudget budget = new CosmeticParticleBudget();
        assertTrue(budget.shouldSuppress(true, true, 0));
        assertFalse(budget.shouldSuppress(true, false, 0));
        assertFalse(budget.shouldSuppress(false, true, 0));
    }
}
