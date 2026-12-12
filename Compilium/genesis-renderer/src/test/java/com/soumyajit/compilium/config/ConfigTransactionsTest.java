package com.soumyajit.compilium.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class ConfigTransactionsTest {
    private static ConfigTransactions.Snapshot snap(String value) {
        return new ConfigTransactions.Snapshot(2, Map.of("value", value));
    }
    static final class Memory implements ConfigTransactions.Store {
        ConfigTransactions.Snapshot value = snap("old");
        boolean fail;
        public ConfigTransactions.Snapshot read() { return value; }
        public void write(ConfigTransactions.Snapshot next) throws IOException {
            if (fail) throw new IOException("disk failure");
            value = next;
        }
    }
    @Test void stagedCancelResetAndValidation() throws Exception {
        var store = new Memory();
        var service = new ConfigTransactions(store, s -> {
            if (s.values().get("value").equals("invalid")) throw new IllegalArgumentException();
        }, s -> {});
        var edit = service.edit();
        edit.set("value", "new");
        assertTrue(edit.dirty());
        assertEquals(snap("old"), service.current());
        edit.reset(); assertFalse(edit.dirty());
        edit.set("value", "invalid");
        assertThrows(IllegalArgumentException.class, edit::apply);
        assertEquals(snap("old"), store.value);
        edit.cancel();
        assertThrows(IllegalStateException.class, edit::staged);
    }
    @Test void conflictAndFailedWriteDoNotPublish() throws Exception {
        var store = new Memory();
        var published = new AtomicReference<ConfigTransactions.Snapshot>();
        var service = new ConfigTransactions(store, s -> {}, published::set);
        var first = service.edit(); var stale = service.edit();
        first.set("value", "first"); first.apply();
        stale.set("value", "stale");
        assertThrows(ConfigTransactions.ConflictException.class, stale::apply);
        var edit = service.edit(); edit.set("value", "fail"); store.fail = true;
        assertThrows(IOException.class, edit::apply);
        assertEquals(snap("first"), service.current());
        assertEquals(snap("first"), published.get());
    }
    @Test void failedRuntimeApplicationAttemptsDiskAndRuntimeRollback() throws Exception {
        var store = new Memory();
        var published = new AtomicReference<ConfigTransactions.Snapshot>();
        var service = new ConfigTransactions(store, s -> {}, s -> {
            published.set(s);
            if (s.equals(snap("new"))) throw new Exception("renderer failed");
        });
        var edit = service.edit(); edit.set("value", "new");
        var failure = assertThrows(ConfigTransactions.ApplyException.class, edit::apply);
        assertFalse(failure.recoveryRequired());
        assertEquals(snap("old"), store.value);
        assertEquals(snap("old"), published.get());
        assertEquals(snap("old"), service.current());
    }
    @Test void failedCompensationBlocksFurtherEdits() throws Exception {
        var store = new Memory();
        var service = new ConfigTransactions(store, s -> {}, s -> { throw new Exception("failed"); });
        var edit = service.edit(); edit.set("value", "new");
        assertTrue(assertThrows(ConfigTransactions.ApplyException.class, edit::apply).recoveryRequired());
        assertThrows(IllegalStateException.class, service::edit);
    }
    @Test void atomicStoreSurvivesRestartAndRecoversBackup(@TempDir Path dir) throws Exception {
        var path = dir.resolve("settings.dat");
        var store = new ConfigTransactions.AtomicFileStore(path);
        store.write(snap("old")); store.write(snap("new"));
        assertEquals(snap("new"), new ConfigTransactions.AtomicFileStore(path).read());
        Files.writeString(path, "broken");
        assertThrows(IOException.class, store::read);
        store.recoverBackup();
        assertEquals(snap("old"), store.read());
    }
    @Test void externalEditConflicts() throws Exception {
        var store = new Memory(); var service = new ConfigTransactions(store, s -> {}, s -> {});
        var edit = service.edit(); edit.set("value", "new"); store.value = snap("external");
        assertThrows(ConfigTransactions.ConflictException.class, edit::apply);
        assertEquals(snap("external"), store.value);
    }
    @Test void storeThatMutatesThenThrowsRequiresRecovery() throws Exception {
        var store = new ConfigTransactions.Store() {
            ConfigTransactions.Snapshot value = snap("old");
            public ConfigTransactions.Snapshot read() { return value; }
            public void write(ConfigTransactions.Snapshot next) throws IOException {
                value = next;
                throw new IOException("failed after mutation");
            }
        };
        var service = new ConfigTransactions(store, s -> {}, s -> fail("must not publish"));
        var edit = service.edit(); edit.set("value", "new");
        assertThrows(IOException.class, edit::apply);
        assertTrue(service.recoveryRequired());
        assertEquals(snap("old"), service.current());
        assertThrows(IllegalStateException.class, service::edit);
    }
}
