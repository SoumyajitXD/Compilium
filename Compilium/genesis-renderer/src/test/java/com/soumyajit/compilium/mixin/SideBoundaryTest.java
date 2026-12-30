package com.soumyajit.compilium.mixin;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class SideBoundaryTest {
    private static final Set<String> COMMON = Set.of(
            "com.soumyajit.compilium.Compilium",
            "me.jellysquid.mods.sodium.RendererMod",
            "me.jellysquid.mods.sodium.client.RubidiumStub",
            "com.soumyajit.compilium.mixin.CompiliumMixinPlugin",
            "com.soumyajit.compilium.mixin.UpstreamMixinPlugin",
            "me.jellysquid.mods.sodium.mixin.SodiumMixinPlugin");

    @Test void commonEntrypointsLinkTheirDeclaredMembersWithClientClassesAbsent() throws Exception {
        List<String> denied = List.of("net.minecraft.client.", "net.minecraftforge.client.",
                "com.mojang.blaze3d.", "org.lwjgl.", "com.soumyajit.compilium.client.",
                "me.jellysquid.mods.sodium.client.");
        ClassLoader isolated = new ClassLoader(getClass().getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (COMMON.contains(name)) {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> type = findLoadedClass(name);
                        if (type == null) {
                            String file = name.replace('.', '/') + ".class";
                            try (var input = getParent().getResourceAsStream(file)) {
                                if (input == null) throw new ClassNotFoundException(name);
                                byte[] bytes = input.readAllBytes();
                                type = defineClass(name, bytes, 0, bytes.length);
                            } catch (IOException failure) {
                                throw new ClassNotFoundException(name, failure);
                            }
                        }
                        if (resolve) resolveClass(type);
                        return type;
                    }
                }
                for (String prefix : denied) {
                    if (name.startsWith(prefix)) throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };
        for (String name : COMMON) {
            Class<?> type = Class.forName(name, true, isolated);
            assertSame(isolated, type.getClassLoader());
            assertDoesNotThrow(type::getDeclaredConstructors);
            assertDoesNotThrow(type::getDeclaredFields);
            assertDoesNotThrow(type::getDeclaredMethods);
        }
        assertThrows(ClassNotFoundException.class,
                () -> isolated.loadClass("net.minecraft.client.Minecraft"));
    }
}
