package com.soumyajit.compilium.caie;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class LearningPersistenceTest {
    @TempDir Path dir;
    @Test void loadsAndFlushesLatestSnapshotOnShutdown() throws Exception {
        Path path = dir.resolve("model.dat");
        var errors = new java.util.concurrent.CopyOnWriteArrayList<Throwable>();
        var persistence = new LearningPersistence(path, "v1", errors::add);
        assertTrue(persistence.loaded().get(3, TimeUnit.SECONDS).isEmpty());
        var latest = Map.of("stable:action", new AdaptiveController.Estimate(2, 1.5, .5));
        persistence.save(Map.of("stable:action", new AdaptiveController.Estimate(1, 1, 0)));
        persistence.save(latest);
        persistence.closeAsync().get(3, TimeUnit.SECONDS);
        assertEquals(latest, LearningStore.load(path, "v1"));
        assertTrue(errors.isEmpty());
        assertTrue(LearningStore.load(path, "different").isEmpty());
    }
    @Test void corruptedFileFailsClosedAndCanBeReset() throws Exception {
        Path path = dir.resolve("model.dat");
        Files.write(path, new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9});
        var persistence = new LearningPersistence(path, "v1", fail -> fail(fail));
        assertTrue(persistence.loaded().get(3, TimeUnit.SECONDS).isEmpty());
        persistence.save(Map.of());
        persistence.closeAsync().get(3, TimeUnit.SECONDS);
        assertEquals(Map.of(), LearningStore.load(path, "v1"));
        assertTrue(Files.size(path) > 9);
    }
    @Test void failedWriteIsNotMarkedSaved() throws Exception {
        Path target = dir.resolve("directory-as-target");
        Files.createDirectory(target);
        var errors = new java.util.concurrent.CopyOnWriteArrayList<Throwable>();
        var persistence = new LearningPersistence(target, "v1", errors::add);
        persistence.loaded().get(3, TimeUnit.SECONDS);
        var snapshot = Map.of("stable:action", new AdaptiveController.Estimate(1, 2, 0));
        assertTrue(persistence.save(snapshot));
        persistence.closeAsync().get(3, TimeUnit.SECONDS);
        assertFalse(persistence.isSaved(snapshot));
        assertFalse(errors.isEmpty());
    }
}
