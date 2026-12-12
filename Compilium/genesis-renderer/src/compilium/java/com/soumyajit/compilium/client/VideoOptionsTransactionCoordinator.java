package com.soumyajit.compilium.client;

import com.soumyajit.compilium.Compilium;
import me.jellysquid.mods.sodium.client.gui.console.message.MessageLevel;
import me.jellysquid.mods.sodium.client.gui.options.Option;
import me.jellysquid.mods.sodium.client.gui.options.OptionFlag;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpl;
import me.jellysquid.mods.sodium.client.gui.options.storage.OptionStorage;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Coordinates Apply transactions across Compilium and inherited/other option stores.
 * Prevents mixed-store mutations, stages non-Compilium options before persistence so
 * failed saves never produce false clean UI states, and surfaces runtime reload failures.
 */
public final class VideoOptionsTransactionCoordinator {
    public enum ApplyOutcome {
        NO_CHANGES,
        MIXED_STORE_REJECTED,
        RECOVERY_BLOCKED,
        SAVE_FAILED,
        ROLLBACK_FAILED,
        RUNTIME_EFFECT_FAILED,
        APPLIED
    }

    private VideoOptionsTransactionCoordinator() { }

    public static ApplyOutcome apply(
            List<Option<?>> changed,
            CompiliumOptionStorage compilium,
            Consumer<EnumSet<OptionFlag>> reloadEffects,
            BiConsumer<MessageLevel, String> logger
    ) {
        if (changed == null || changed.isEmpty()) {
            return ApplyOutcome.NO_CHANGES;
        }

        boolean hasCompilium = changed.stream().anyMatch(option -> option.getStorage() == compilium);
        boolean hasOtherStore = changed.stream().anyMatch(option -> option.getStorage() != compilium);
        if (hasCompilium && hasOtherStore) {
            logger.accept(MessageLevel.SEVERE,
                    "Mixed Compilium and other video settings cannot be applied together. Pending edits were kept; Undo resets all pending changes.");
            return ApplyOutcome.MIXED_STORE_REJECTED;
        }

        EnumSet<OptionFlag> flags = EnumSet.noneOf(OptionFlag.class);
        for (Option<?> option : changed) {
            flags.addAll(option.getFlags());
        }

        if (hasCompilium) {
            if (compilium.isRecoveryRequired()) {
                logger.accept(MessageLevel.SEVERE,
                        "Compilium configuration requires recovery before further saves. Undo pending changes or restart to recover.");
                return ApplyOutcome.RECOVERY_BLOCKED;
            }
            try {
                compilium.applyOptions(changed);
            } catch (RuntimeException failure) {
                Compilium.LOGGER.error("Compilium settings save failed; pending edits retained", failure);
                boolean rollbackFailed = CompiliumOptionStorage.recoveryRequired(failure);
                String message = rollbackFailed
                        ? "Compilium rollback failed. Disk and runtime may differ; check the log and recover configuration before retrying."
                        : "Compilium settings could not be saved. Changes remain pending; check the log for details.";
                logger.accept(MessageLevel.SEVERE, message);
                return rollbackFailed ? ApplyOutcome.ROLLBACK_FAILED : ApplyOutcome.SAVE_FAILED;
            }
            return runEffects(flags, reloadEffects, logger, "Compilium");
        }

        Set<OptionStorage<?>> dirtyStorages = new LinkedHashSet<>();
        for (Option<?> option : changed) {
            if (option instanceof OptionImpl<?, ?> impl) {
                impl.stageChanges();
            } else {
                option.applyChanges();
            }
            dirtyStorages.add(option.getStorage());
        }

        try {
            for (OptionStorage<?> storage : dirtyStorages) {
                storage.save();
            }
        } catch (RuntimeException failure) {
            Compilium.LOGGER.error("Video settings save failed; pending edits retained", failure);
            logger.accept(MessageLevel.SEVERE,
                    "Video settings could not be saved to disk; runtime and disk may differ. Changes remain pending for retry or Undo.");
            return ApplyOutcome.SAVE_FAILED;
        }

        for (Option<?> option : changed) {
            if (option instanceof OptionImpl<?, ?> impl) {
                impl.commitStagedChanges();
            }
        }

        return runEffects(flags, reloadEffects, logger, "Video");
    }

    private static ApplyOutcome runEffects(
            EnumSet<OptionFlag> flags,
            Consumer<EnumSet<OptionFlag>> reloadEffects,
            BiConsumer<MessageLevel, String> logger,
            String groupLabel
    ) {
        try {
            reloadEffects.accept(flags);
            return ApplyOutcome.APPLIED;
        } catch (RuntimeException effectFailure) {
            Compilium.LOGGER.error("{} settings were saved, but runtime reload failed", groupLabel, effectFailure);
            String detail = effectFailure.getMessage() != null ? effectFailure.getMessage() : effectFailure.getClass().getSimpleName();
            logger.accept(MessageLevel.SEVERE,
                    groupLabel + " settings were saved to disk, but runtime reload failed: " + detail);
            return ApplyOutcome.RUNTIME_EFFECT_FAILED;
        }
    }
}
