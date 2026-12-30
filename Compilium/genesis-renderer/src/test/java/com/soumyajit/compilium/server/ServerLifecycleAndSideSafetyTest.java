package com.soumyajit.compilium.server;

import com.soumyajit.compilium.config.ServerConfig;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

final class ServerLifecycleAndSideSafetyTest {
    @Test
    void lifecycleHandlerMeasuresTickDurationAndIsolatesSessions() {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        List<String> infos = new ArrayList<>();
        List<String> warns = new ArrayList<>();
        ServerTickObserver observer = new ServerTickObserver(40.0, 0.1, 20, () -> 0.25);
        ServerCaieEngine engine = new ServerCaieEngine(observer);
        ServerConfig.Snapshot cfg = new ServerConfig.Snapshot(true, true, 40.0, 10, 60, 0.85, 10, 5);

        ServerLifecycleHandler handler = new ServerLifecycleHandler(engine, () -> cfg, clock::get, infos::add, warns::add);
        assertEquals(ServerWorkloadState.STOPPED, engine.getState());

        // Ticks before server start are ignored safely
        handler.handleTickStart();
        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(12));
        handler.handleTickEnd();
        assertEquals(0L, engine.observer().getSampleCount());

        handler.handleServerStarting();
        assertTrue(engine.isRunning());
        assertEquals(ServerWorkloadState.WARMING_UP, engine.getState());

        for (int i = 0; i < 6; i++) {
            handler.handleTickStart();
            clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(15));
            handler.handleTickEnd();
        }
        assertEquals(6L, engine.observer().getSampleCount());
        assertEquals(15.0, engine.observer().getLastTickMs(), 1e-6);
        assertEquals(ServerWorkloadState.STABLE, engine.getState());
        assertTrue(infos.isEmpty());
        assertTrue(warns.isEmpty());

        handler.handleServerStopped();
        assertFalse(engine.isRunning());
        assertFalse(handler.isInTick());
        assertEquals(ServerWorkloadState.STOPPED, engine.getState());
        assertEquals(0L, engine.observer().getSampleCount());
    }

    @Test
    void serverConfigCompatibilityAndCompiliumEntrypointContainZeroClientImports() throws Exception {
        List<Path> dirsToScan = List.of(
                Path.of("src/compilium/java/com/soumyajit/compilium/server"),
                Path.of("src/compilium/java/com/soumyajit/compilium/config"),
                Path.of("src/compilium/java/com/soumyajit/compilium/compatibility")
        );
        List<String> forbidden = List.of(
                "import net.minecraft.client.",
                "import net.minecraftforge.client.",
                "import com.mojang.blaze3d.",
                "import org.lwjgl.",
                "import com.soumyajit.compilium.client."
        );

        for (Path dir : dirsToScan) {
            try (Stream<Path> files = Files.walk(dir)) {
                List<Path> javaFiles = files.filter(p -> p.toString().endsWith(".java")).toList();
                assertFalse(javaFiles.isEmpty(), "Expected Java files in " + dir);
                for (Path file : javaFiles) {
                    String content = Files.readString(file);
                    for (String token : forbidden) {
                        assertFalse(content.contains(token),
                                "Forbidden client/rendering import '" + token + "' in " + file);
                    }
                }
            }
        }
    }

    @Test
    void serverClassesLoadWithClientClassesAbsent() throws Exception {
        List<String> serverClasses = List.of(
                "com.soumyajit.compilium.server.ServerWorkloadState",
                "com.soumyajit.compilium.server.ServerAdvisory",
                "com.soumyajit.compilium.server.ServerTickObserver",
                "com.soumyajit.compilium.server.ServerCaieEngine",
                "com.soumyajit.compilium.server.ServerLifecycleHandler",
                "com.soumyajit.compilium.config.ServerConfig"
        );
        List<String> denied = List.of(
                "net.minecraft.client.",
                "net.minecraftforge.client.",
                "com.mojang.blaze3d.",
                "org.lwjgl.",
                "com.soumyajit.compilium.client.",
                "me.jellysquid.mods.sodium.client."
        );
        ClassLoader isolated = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                for (String prefix : denied) {
                    if (name.startsWith(prefix)) {
                        throw new ClassNotFoundException(name);
                    }
                }
                return super.loadClass(name, resolve);
            }
        };
        for (String name : serverClasses) {
            Class<?> loaded = Class.forName(name, false, isolated);
            assertDoesNotThrow(loaded::getDeclaredConstructors);
            assertDoesNotThrow(loaded::getDeclaredFields);
            assertDoesNotThrow(loaded::getDeclaredMethods);
        }
    }
}
