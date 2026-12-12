package com.soumyajit.compilium.optimization;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;

import java.util.Optional;

/**
 * Zero-allocation check for the {@code "deadmau5"} name-tag Easter egg in {@code EntityRenderer.renderNameTag},
 * avoiding {@link Component#getString()} {@code StringBuilder} and {@code String} allocations per entity.
 */
public final class EntityNameTagOptimizer {
    private static final String TARGET = "deadmau5";
    private static final int TARGET_LENGTH = TARGET.length();
    private static final Optional<Boolean> MISMATCH = Optional.of(Boolean.FALSE);
    private static volatile boolean enabled;
    private static final ThreadLocal<Deadmau5Visitor> LOCAL_VISITOR = ThreadLocal.withInitial(Deadmau5Visitor::new);

    private EntityNameTagOptimizer() { }

    public static void setEnabled(boolean value) { enabled = value; }
    public static boolean isEnabled() { return enabled; }

    /**
     * Returns {@code true} iff {@code component.getString()} equals {@code "deadmau5"},
     * without allocating a {@code StringBuilder} or {@code String}.
     */
    public static boolean isDeadmau5(Component component) {
        if (component == null) {
            return false;
        }
        Deadmau5Visitor visitor = LOCAL_VISITOR.get();
        if (visitor.inUse) {
            return TARGET.equals(component.getString());
        }
        visitor.begin();
        try {
            Optional<Boolean> mismatch = component.visit(visitor);
            return mismatch.isEmpty() && visitor.matchIndex == TARGET_LENGTH;
        } finally {
            visitor.end();
        }
    }

    private static final class Deadmau5Visitor implements FormattedText.ContentConsumer<Boolean> {
        private int matchIndex;
        private boolean inUse;

        private void begin() {
            this.inUse = true;
            this.matchIndex = 0;
        }

        @Override
        public Optional<Boolean> accept(String segment) {
            int len = segment.length();
            for (int i = 0; i < len; i++) {
                if (this.matchIndex >= TARGET_LENGTH || segment.charAt(i) != TARGET.charAt(this.matchIndex)) {
                    return MISMATCH;
                }
                this.matchIndex++;
            }
            return Optional.empty();
        }

        private void end() {
            this.inUse = false;
            this.matchIndex = 0;
        }
    }
}
