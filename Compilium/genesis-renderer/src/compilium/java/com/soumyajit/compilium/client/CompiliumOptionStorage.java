package com.soumyajit.compilium.client;

import com.soumyajit.compilium.Compilium;
import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import com.soumyajit.compilium.config.ConfigTransactions;
import me.jellysquid.mods.sodium.client.gui.console.Console;
import me.jellysquid.mods.sodium.client.gui.console.message.MessageLevel;
import me.jellysquid.mods.sodium.client.gui.options.storage.OptionStorage;
import net.minecraft.network.chat.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import me.jellysquid.mods.sodium.client.gui.options.Option;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpl;

/**
 * Bridges Embeddium's {@link OptionStorage} to Compilium's authoritative,
 * transaction-safe {@link CompiliumConfigService}.
 * <p>
 * Pending edits are staged in-memory until {@link #save()} commits them atomically
 * via {@link CompiliumConfigService.EditSession}.
 */
public final class CompiliumOptionStorage implements OptionStorage<CompiliumOptionStorage.MutableView> {
    public static final CompiliumOptionStorage INSTANCE = new CompiliumOptionStorage();

    public static final class MutableView {
        private final Map<String, Object> staged = new LinkedHashMap<>();

        public CompiliumConfigSnapshot base() {
            return CompiliumConfigService.effectiveOrDefaults();
        }

        public boolean getBoolean(String key) {
            Object v = staged.get(key);
            return v instanceof Boolean b ? b : base().getBoolean(key);
        }

        public int getInt(String key) {
            Object v = staged.get(key);
            return v instanceof Integer i ? i : base().getInt(key);
        }

        public double getDouble(String key) {
            Object v = staged.get(key);
            return v instanceof Double d ? d : base().getDouble(key);
        }

        public String getString(String key) {
            Object v = staged.get(key);
            return v instanceof String s ? s : base().getString(key);
        }

        public void set(String key, Object value) {
            staged.put(key, value);
        }

        public boolean hasStaged() {
            return !staged.isEmpty();
        }

        public void clearStaged() {
            staged.clear();
        }

        Map<String, Object> stagedEntries() {
            return staged;
        }
    }

    private final MutableView view = new MutableView();

    private CompiliumOptionStorage() { }

    @Override
    public MutableView getData() {
        return view;
    }

    @Override
    public void save() {
        if (!view.hasStaged()) {
            return;
        }
        CompiliumConfigService svc = CompiliumConfigService.globalOrNull();
        if (svc == null) {
            throw new IllegalStateException("Compilium configuration is unavailable; settings were not saved.");
        }
        try {
            CompiliumConfigService.EditSession session = svc.beginEdit();
            for (Map.Entry<String, Object> entry : view.stagedEntries().entrySet()) {
                session.set(entry.getKey(), entry.getValue());
            }
            session.apply();
            view.clearStaged();
        } catch (Exception failure) {
            throw new IllegalStateException("Could not save Compilium settings; changes remain pending. "
                    + "If recovery failed, restore the configuration before retrying.", failure);
        }
    }

    /** Save a single Compilium store before marking any of its options clean. */
    public void applyOptions(List<Option<?>> options) {
        for (Option<?> option : options) {
            if (option.getStorage() != this || !(option instanceof OptionImpl<?, ?>)) {
                throw new IllegalStateException("Unsupported Compilium option transaction");
            }
        }
        try {
            for (Option<?> option : options) ((OptionImpl<?, ?>) option).stageChanges();
            save();
        } catch (RuntimeException failure) {
            // The edit widgets still hold their original baselines and pending values.
            discard();
            throw failure;
        }
        for (Option<?> option : options) ((OptionImpl<?, ?>) option).commitStagedChanges();
    }
    /** Returns true when a prior failed rollback requires manual recovery before further Compilium saves. */
    public boolean isRecoveryRequired() {
        CompiliumConfigService svc = CompiliumConfigService.globalOrNull();
        return svc != null && svc.recoveryRequired();
    }

    /** Distinguish an unsuccessful compensation from an ordinary failed save. */
    public static boolean recoveryRequired(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConfigTransactions.ApplyException apply && apply.recoveryRequired()) return true;
        }
        return false;
    }

    public void discard() {
        view.clearStaged();
    }
}
