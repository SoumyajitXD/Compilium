package com.soumyajit.compilium.client;

import com.soumyajit.compilium.config.CompiliumConfigService;
import me.jellysquid.mods.sodium.client.gui.console.message.MessageLevel;
import me.jellysquid.mods.sodium.client.gui.options.Option;
import me.jellysquid.mods.sodium.client.gui.options.OptionFlag;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpl;
import me.jellysquid.mods.sodium.client.gui.options.control.Control;
import me.jellysquid.mods.sodium.client.gui.options.control.ControlElement;
import me.jellysquid.mods.sodium.client.gui.options.storage.OptionStorage;
import me.jellysquid.mods.sodium.client.util.Dim2i;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VideoOptionsTransactionCoordinatorTest {
    private final CompiliumOptionStorage compilium = CompiliumOptionStorage.INSTANCE;

    @AfterEach
    void cleanup() {
        compilium.discard();
        CompiliumConfigService.resetGlobalForTesting();
    }

    private static final class FakeOtherData {
        boolean value = false;
    }

    private static final class FakeOtherStorage implements OptionStorage<FakeOtherData> {
        final FakeOtherData data = new FakeOtherData();
        boolean failNextSave = false;
        int saveCount = 0;

        @Override
        public FakeOtherData getData() {
            return data;
        }

        @Override
        public void save() {
            if (failNextSave) {
                throw new IllegalStateException("simulated other-store save failure");
            }
            saveCount++;
        }
    }

    private OptionImpl<CompiliumOptionStorage.MutableView, Boolean> compiliumOption() {
        return OptionImpl.createBuilder(Boolean.class, compilium)
                .setName(Component.literal("HUD"))
                .setTooltip(Component.literal("HUD"))
                .setBinding((data, value) -> data.set("extras.fpsOverlayEnabled", value),
                        data -> data.getBoolean("extras.fpsOverlayEnabled"))
                .setControl(VideoOptionsTransactionCoordinatorTest::dummyControl)
                .build();
    }

    private OptionImpl<FakeOtherData, Boolean> otherOption(FakeOtherStorage otherStorage, OptionFlag... flags) {
        var builder = OptionImpl.createBuilder(Boolean.class, otherStorage)
                .setName(Component.literal("Other"))
                .setTooltip(Component.literal("Other"))
                .setBinding((data, value) -> data.value = value, data -> data.value)
                .setControl(VideoOptionsTransactionCoordinatorTest::dummyControl);
        if (flags.length > 0) {
            builder.setFlags(flags);
        }
        return builder.build();
    }

    private static <T> Control<T> dummyControl(Option<T> option) {
        return new Control<>() {
            @Override
            public Option<T> getOption() { return option; }
            @Override
            public ControlElement<T> createElement(Dim2i dim) { return null; }
            @Override
            public int getMaxWidth() { return 0; }
        };
    }

    @Test
    void mixedStoreEditsAreRejectedWithoutMutationAndRemainPending(@TempDir Path dir) {
        CompiliumConfigService.initializeGlobal(dir);
        FakeOtherStorage otherStorage = new FakeOtherStorage();
        var compOpt = compiliumOption();
        var otherOpt = otherOption(otherStorage);
        boolean compBefore = compOpt.getValue();
        boolean otherBefore = otherOpt.getValue();

        compOpt.setValue(!compBefore);
        otherOpt.setValue(!otherBefore);

        List<String> messages = new ArrayList<>();
        AtomicBoolean reloaded = new AtomicBoolean(false);
        var outcome = VideoOptionsTransactionCoordinator.apply(
                List.of(compOpt, otherOpt),
                compilium,
                flags -> reloaded.set(true),
                (level, msg) -> {
                    assertEquals(MessageLevel.SEVERE, level);
                    messages.add(msg);
                }
        );

        assertEquals(VideoOptionsTransactionCoordinator.ApplyOutcome.MIXED_STORE_REJECTED, outcome);
        assertFalse(reloaded.get());
        assertEquals(0, otherStorage.saveCount);
        assertEquals(otherBefore, otherStorage.data.value);
        assertEquals(compBefore, CompiliumConfigService.globalOrNull().committed().getBoolean("extras.fpsOverlayEnabled"));
        assertTrue(compOpt.hasChanged());
        assertTrue(otherOpt.hasChanged());
        assertEquals(1, messages.size());
    }

    @Test
    void compiliumOnlySaveSucceedsAndMarksClean(@TempDir Path dir) {
        CompiliumConfigService.initializeGlobal(dir);
        var compOpt = compiliumOption();
        boolean before = compOpt.getValue();
        compOpt.setValue(!before);

        AtomicInteger reloads = new AtomicInteger();
        var outcome = VideoOptionsTransactionCoordinator.apply(
                List.of(compOpt),
                compilium,
                flags -> reloads.incrementAndGet(),
                (level, msg) -> fail("Unexpected message: " + msg)
        );

        assertEquals(VideoOptionsTransactionCoordinator.ApplyOutcome.APPLIED, outcome);
        assertEquals(1, reloads.get());
        assertFalse(compOpt.hasChanged());
        assertEquals(!before, CompiliumConfigService.globalOrNull().committed().getBoolean("extras.fpsOverlayEnabled"));
    }

    @Test
    void otherStoreSaveFailurePreventsFalseCleanStateAndAllowsRetry(@TempDir Path dir) {
        CompiliumConfigService.initializeGlobal(dir);
        FakeOtherStorage otherStorage = new FakeOtherStorage();
        otherStorage.failNextSave = true;
        var otherOpt = otherOption(otherStorage);
        otherOpt.setValue(true);

        List<String> messages = new ArrayList<>();
        var outcome = VideoOptionsTransactionCoordinator.apply(
                List.of(otherOpt),
                compilium,
                flags -> fail("Should not reload on save failure"),
                (level, msg) -> {
                    assertEquals(MessageLevel.SEVERE, level);
                    messages.add(msg);
                }
        );

        assertEquals(VideoOptionsTransactionCoordinator.ApplyOutcome.SAVE_FAILED, outcome);
        assertTrue(otherOpt.hasChanged(), "Failed save must NOT mark option clean");
        assertEquals(1, messages.size());

        otherStorage.failNextSave = false;
        var retry = VideoOptionsTransactionCoordinator.apply(
                List.of(otherOpt),
                compilium,
                flags -> { },
                (level, msg) -> fail("Unexpected message on retry: " + msg)
        );
        assertEquals(VideoOptionsTransactionCoordinator.ApplyOutcome.APPLIED, retry);
        assertFalse(otherOpt.hasChanged());
        assertEquals(1, otherStorage.saveCount);
    }

    @Test
    void runtimeEffectFailureIsReportedClearly(@TempDir Path dir) {
        CompiliumConfigService.initializeGlobal(dir);
        var compOpt = compiliumOption();
        compOpt.setValue(!compOpt.getValue());

        List<String> messages = new ArrayList<>();
        var outcome = VideoOptionsTransactionCoordinator.apply(
                List.of(compOpt),
                compilium,
                flags -> { throw new IllegalStateException("renderer reload crashed"); },
                (level, msg) -> {
                    assertEquals(MessageLevel.SEVERE, level);
                    messages.add(msg);
                }
        );

        assertEquals(VideoOptionsTransactionCoordinator.ApplyOutcome.RUNTIME_EFFECT_FAILED, outcome);
        assertEquals(1, messages.size());
        assertTrue(messages.get(0).contains("runtime reload failed"));
    }

    @Test
    void recoveryRequiredBlocksSubsequentCompiliumAppliesUntilCancelled(@TempDir Path dir) {
        CompiliumConfigService.initializeGlobal(dir);
        var svc = CompiliumConfigService.globalOrNull();
        svc.addListener((eff, com) -> {
            if (eff.fpsOverlayEnabled()) {
                throw new IllegalStateException("simulated listener failure");
            }
        });

        var compOpt = compiliumOption();
        compOpt.setValue(true);

        // First apply succeeds in saving to disk, then fails in listener, then rolls back cleanly
        List<String> messages = new ArrayList<>();
        var firstOutcome = VideoOptionsTransactionCoordinator.apply(
                List.of(compOpt),
                compilium,
                flags -> { },
                (level, msg) -> messages.add(msg)
        );
        assertEquals(VideoOptionsTransactionCoordinator.ApplyOutcome.SAVE_FAILED, firstOutcome);
        assertFalse(svc.recoveryRequired());
        assertTrue(compOpt.hasChanged());

        // Now force rollback failure by adding a listener that throws even during rollback
        svc.addListener((eff, com) -> {
            throw new IllegalStateException("simulated rollback listener failure");
        });
        var secondOutcome = VideoOptionsTransactionCoordinator.apply(
                List.of(compOpt),
                compilium,
                flags -> { },
                (level, msg) -> messages.add(msg)
        );
        assertEquals(VideoOptionsTransactionCoordinator.ApplyOutcome.ROLLBACK_FAILED, secondOutcome);
        assertTrue(svc.recoveryRequired());
        assertTrue(compilium.isRecoveryRequired());

        // Subsequent Compilium applies must be blocked by RECOVERY_BLOCKED
        var blockedOutcome = VideoOptionsTransactionCoordinator.apply(
                List.of(compOpt),
                compilium,
                flags -> { },
                (level, msg) -> messages.add(msg)
        );
        assertEquals(VideoOptionsTransactionCoordinator.ApplyOutcome.RECOVERY_BLOCKED, blockedOutcome);

        // Cancel restores clean UI widget state
        compilium.discard();
        compOpt.reset();
        assertFalse(compOpt.hasChanged());
    }
}
