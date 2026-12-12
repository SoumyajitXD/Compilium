package com.soumyajit.compilium.client;

import com.soumyajit.compilium.config.CompiliumConfigService;
import com.soumyajit.compilium.config.ConfigTransactions;
import com.soumyajit.compilium.config.CompiliumConfigSnapshot;
import me.jellysquid.mods.sodium.client.gui.options.Option;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpl;
import me.jellysquid.mods.sodium.client.gui.options.control.Control;
import me.jellysquid.mods.sodium.client.gui.options.control.ControlElement;
import me.jellysquid.mods.sodium.client.util.Dim2i;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class CompiliumOptionStorageTransactionTest {
    private final CompiliumOptionStorage storage = CompiliumOptionStorage.INSTANCE;

    @AfterEach void cleanup() {
        storage.discard();
        CompiliumConfigService.resetGlobalForTesting();
    }

    private OptionImpl<CompiliumOptionStorage.MutableView, Boolean> option() {
        return OptionImpl.createBuilder(Boolean.class, storage)
                .setName(Component.literal("HUD"))
                .setTooltip(Component.literal("HUD"))
                .setBinding((data, value) -> data.set("extras.fpsOverlayEnabled", value),
                        data -> data.getBoolean("extras.fpsOverlayEnabled"))
                .setControl(option -> new Control<Boolean>() {
                    public Option<Boolean> getOption() { return option; }
                    public ControlElement<Boolean> createElement(Dim2i dim) { return null; }
                    public int getMaxWidth() { return 0; }
                }).build();
    }

    @Test void unavailableStorePreservesPendingUiAndRetrySucceeds(@TempDir Path dir) {
        CompiliumConfigService.resetGlobalForTesting();
        storage.discard();
        var option = option();
        boolean before = option.getValue();
        option.setValue(!before);
        assertThrows(IllegalStateException.class, () -> storage.applyOptions(List.of(option)));
        assertTrue(option.hasChanged());
        assertEquals(!before, option.getValue());
        assertFalse(storage.getData().hasStaged());
        assertEquals(before, storage.getData().getBoolean("extras.fpsOverlayEnabled"));
        CompiliumConfigService.initializeGlobal(dir);
        storage.applyOptions(List.of(option));
        assertFalse(option.hasChanged());
        assertEquals(!before, CompiliumConfigService.globalOrNull().committed().getBoolean("extras.fpsOverlayEnabled"));
    }

    @Test void cancelDiscardsPendingWithoutPersistence(@TempDir Path dir) {
        CompiliumConfigService.resetGlobalForTesting();
        CompiliumConfigService.initializeGlobal(dir);
        var option = option();
        boolean before = option.getValue();
        option.setValue(!before);
        storage.discard();
        option.reset();
        assertFalse(option.hasChanged());
        assertEquals(before, CompiliumConfigService.globalOrNull().committed().getBoolean("extras.fpsOverlayEnabled"));
    }
    @Test void detectsIncompleteRollbackThroughWrappedSaveException() throws Exception {
        var oldValue = new ConfigTransactions.Snapshot(1, Map.of("key", "old"));
        class Memory implements ConfigTransactions.Store {
            ConfigTransactions.Snapshot value = oldValue;
            public ConfigTransactions.Snapshot read() { return value; }
            public void write(ConfigTransactions.Snapshot next) { value = next; }
        }
        var store = new Memory();
        var transactions = new ConfigTransactions(store, value -> {}, value -> { throw new Exception("runtime failed"); });
        var edit = transactions.edit();
        edit.set("key", "new");
        var failure = assertThrows(ConfigTransactions.ApplyException.class, edit::apply);
        assertEquals(oldValue, store.value);
        assertTrue(CompiliumOptionStorage.recoveryRequired(new IllegalStateException("wrapped", failure)));
        assertFalse(CompiliumOptionStorage.recoveryRequired(new IllegalStateException("disk failed")));
        assertThrows(IllegalStateException.class, transactions::edit);
    }
    private static class FaultingFileStore implements ConfigTransactions.Store {
        final ConfigTransactions.AtomicFileStore disk;
        int writes;
        int failOnWrite = -1;
        FaultingFileStore(Path path) throws IOException {
            disk = new ConfigTransactions.AtomicFileStore(path);
            disk.write(CompiliumConfigSnapshot.defaults().toTransactionSnapshot());
        }
        public ConfigTransactions.Snapshot read() throws IOException { return disk.read(); }
        public void write(ConfigTransactions.Snapshot value) throws IOException {
            if (++writes == failOnWrite) throw new IOException("injected write failure");
            disk.write(value);
        }
    }

    private static CompiliumConfigService install(FaultingFileStore disk) throws Exception {
        var service = CompiliumConfigService.withStore(disk);
        var field = CompiliumConfigService.class.getDeclaredField("globalInstance");
        field.setAccessible(true);
        field.set(null, service);
        return service;
    }

    @Test void failedFileWriteRetainsDiskRuntimeAndPendingForRetry(@TempDir Path dir) throws Exception {
        var file = new FaultingFileStore(dir.resolve("settings.dat"));
        var service = install(file);
        var diskBefore = file.read();
        boolean before = service.effective().fpsOverlayEnabled();
        var runtime = new AtomicBoolean(before);
        service.addListener((effective, committed) -> runtime.set(effective.fpsOverlayEnabled()));
        var option = option();
        option.setValue(!before);
        file.failOnWrite = 1;
        assertThrows(IllegalStateException.class, () -> storage.applyOptions(List.of(option)));
        assertEquals(diskBefore, file.read());
        assertEquals(before, service.committed().fpsOverlayEnabled());
        assertEquals(before, service.effective().fpsOverlayEnabled());
        assertEquals(before, runtime.get());
        assertTrue(option.hasChanged());
        assertEquals(!before, option.getValue());
        assertFalse(storage.getData().hasStaged());
        file.failOnWrite = -1;
        storage.applyOptions(List.of(option));
        assertEquals(!before, CompiliumConfigSnapshot.fromTransactionSnapshot(file.read(), 0).fpsOverlayEnabled());
        assertEquals(!before, service.effective().fpsOverlayEnabled());
        assertEquals(!before, runtime.get());
        assertFalse(option.hasChanged());
    }

    @Test void failedPublicationRollsBackDiskAndRuntimeAndCanRetry(@TempDir Path dir) throws Exception {
        var file = new FaultingFileStore(dir.resolve("settings.dat"));
        var service = install(file);
        var diskBefore = file.read();
        boolean before = service.effective().fpsOverlayEnabled();
        var runtime = new AtomicBoolean(before);
        var failOnce = new AtomicBoolean(true);
        service.addListener((effective, committed) -> {
            runtime.set(effective.fpsOverlayEnabled());
            if (effective.fpsOverlayEnabled() != before && failOnce.getAndSet(false)) throw new IOException("injected runtime failure");
        });
        var option = option();
        option.setValue(!before);
        var failure = assertThrows(IllegalStateException.class, () -> storage.applyOptions(List.of(option)));
        assertFalse(CompiliumOptionStorage.recoveryRequired(failure));
        assertEquals(diskBefore, file.read());
        assertEquals(before, service.committed().fpsOverlayEnabled());
        assertEquals(before, service.effective().fpsOverlayEnabled());
        assertEquals(before, runtime.get());
        assertTrue(option.hasChanged());
        assertEquals(!before, option.getValue());
        assertFalse(storage.getData().hasStaged());
        storage.applyOptions(List.of(option));
        assertEquals(!before, CompiliumConfigSnapshot.fromTransactionSnapshot(file.read(), 0).fpsOverlayEnabled());
        assertEquals(!before, runtime.get());
        assertFalse(option.hasChanged());
    }

    @Test void failedDiskRollbackReportsRecoveryAndRetainsPending(@TempDir Path dir) throws Exception {
        var file = new FaultingFileStore(dir.resolve("settings.dat"));
        var service = install(file);
        boolean before = service.effective().fpsOverlayEnabled();
        var runtime = new AtomicBoolean(before);
        service.addListener((effective, committed) -> {
            runtime.set(effective.fpsOverlayEnabled());
            if (effective.fpsOverlayEnabled() != before) throw new IOException("injected runtime failure");
        });
        var option = option();
        option.setValue(!before);
        file.failOnWrite = 2;
        var failure = assertThrows(IllegalStateException.class, () -> storage.applyOptions(List.of(option)));
        assertTrue(CompiliumOptionStorage.recoveryRequired(failure));
        assertTrue(service.recoveryRequired());
        assertEquals(!before, CompiliumConfigSnapshot.fromTransactionSnapshot(file.read(), 0).fpsOverlayEnabled());
        assertEquals(before, service.committed().fpsOverlayEnabled());
        assertEquals(before, service.effective().fpsOverlayEnabled());
        assertEquals(before, runtime.get());
        assertTrue(option.hasChanged());
        assertEquals(!before, option.getValue());
        assertFalse(storage.getData().hasStaged());
        assertThrows(IllegalStateException.class, () -> storage.applyOptions(List.of(option)));
        assertTrue(option.hasChanged());
    }
    @Test void invalidPendingValueDoesNotTouchDiskOrRuntimeAndCanBeCorrected(@TempDir Path dir) throws Exception {
        var file = new FaultingFileStore(dir.resolve("settings.dat"));
        var service = install(file);
        var diskBefore = file.read();
        int before = service.effective().hudUpdateIntervalMs();
        var option = OptionImpl.createBuilder(Integer.class, storage)
                .setName(Component.literal("Refresh"))
                .setTooltip(Component.literal("Refresh"))
                .setBinding((data, value) -> data.set("extras.hudUpdateIntervalMs", value),
                        data -> data.getInt("extras.hudUpdateIntervalMs"))
                .setControl(value -> new Control<Integer>() {
                    public Option<Integer> getOption() { return value; }
                    public ControlElement<Integer> createElement(Dim2i dim) { return null; }
                    public int getMaxWidth() { return 0; }
                }).build();
        option.setValue(99999);
        assertThrows(IllegalStateException.class, () -> storage.applyOptions(List.of(option)));
        assertEquals(diskBefore, file.read());
        assertEquals(before, service.committed().hudUpdateIntervalMs());
        assertEquals(before, service.effective().hudUpdateIntervalMs());
        assertTrue(option.hasChanged());
        assertEquals(99999, option.getValue());
        assertFalse(storage.getData().hasStaged());
        option.setValue(1000);
        storage.applyOptions(List.of(option));
        assertEquals(1000, CompiliumConfigSnapshot.fromTransactionSnapshot(file.read(), 0).hudUpdateIntervalMs());
        assertEquals(1000, service.effective().hudUpdateIntervalMs());
        assertFalse(option.hasChanged());
    }

    @Test void schemaEncodingFailurePreservesDiskRuntimeAndPending(@TempDir Path dir) throws Exception {
        var file = new FaultingFileStore(dir.resolve("settings.dat"));
        var service = install(file);
        var diskBefore = file.read();
        String before = service.effective().hudMode();
        var option = OptionImpl.createBuilder(Boolean.class, storage)
                .setName(Component.literal("Invalid binding"))
                .setTooltip(Component.literal("Invalid binding"))
                .setBinding((data, value) -> data.set("extras.hudMode", 42), data -> false)
                .setControl(value -> new Control<Boolean>() {
                    public Option<Boolean> getOption() { return value; }
                    public ControlElement<Boolean> createElement(Dim2i dim) { return null; }
                    public int getMaxWidth() { return 0; }
                }).build();
        option.setValue(true);
        var failure = assertThrows(IllegalStateException.class, () -> storage.applyOptions(List.of(option)));
        assertInstanceOf(ClassCastException.class, failure.getCause());
        assertEquals(diskBefore, file.read());
        assertEquals(before, service.committed().hudMode());
        assertEquals(before, service.effective().hudMode());
        assertTrue(option.hasChanged());
        assertEquals(true, option.getValue());
        assertFalse(storage.getData().hasStaged());
    }
}
