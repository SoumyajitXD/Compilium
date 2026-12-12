package com.soumyajit.compilium.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CompletedFrameBoundaryTest {
    @Test
    void mappedRenderLoopContainsOneDisplayUpdateAfterForgeEndAndBeforeLimiter() throws Exception {
        List<String> calls = new ArrayList<>();
        try (InputStream in = getClass().getResourceAsStream("/net/minecraft/client/Minecraft.class")) {
            assertNotNull(in, "Mapped Minecraft class must be available to verify the mixin anchor");
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (!name.equals("runTick") || !descriptor.equals("(Z)V")) return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean isInterface) {
                            if (owner.equals("com/mojang/blaze3d/platform/Window") && method.equals("updateDisplay") && desc.equals("()V")) calls.add("swap");
                            if (owner.equals("net/minecraftforge/event/ForgeEventFactory") && method.equals("onRenderTickEnd")) calls.add("end");
                            if (owner.equals("com/mojang/blaze3d/systems/RenderSystem") && method.equals("limitDisplayFPS")) calls.add("limit");
                        }
                    };
                }
            }, 0);
        }
        assertEquals(List.of("end", "swap", "limit"), calls,
                "A changed or repeated target requires reviewing the presentation hook");
    }
}
