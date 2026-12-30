/*
 * This file is part of ImmediatelyFast - https://github.com/RaphiMC/ImmediatelyFast
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
// Modified for Compilium 1.1.0-dev.1: Minecraft 1.20.1 Mojang mappings, lifecycle and compatibility adaptation.
package com.soumyajit.compilium.upstream.immediatelyfast.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.soumyajit.compilium.upstream.immediatelyfast.BufferUploadPolicy;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.nio.ByteBuffer;

/** Reuses existing dynamic vertex and index storage when sufficiently large. */
@Mixin(value = VertexBuffer.class, priority = 500)
public abstract class FastBufferUploadMixin {
    @Unique private int compilium$vertexBufferSize = -1;
    @Unique private int compilium$indexBufferSize = -1;
    @Unique private static Boolean compilium$supportedGpu;

    @Redirect(method = "uploadVertexBuffer",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;glBufferData(ILjava/nio/ByteBuffer;I)V"))
    private void compilium$uploadVertexBuffer(int target, ByteBuffer data, int usage) {
        compilium$vertexBufferSize = compilium$upload(target, data, usage, compilium$vertexBufferSize);
    }

    @Redirect(method = "uploadIndexBuffer",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;glBufferData(ILjava/nio/ByteBuffer;I)V"))
    private void compilium$uploadIndexBuffer(int target, ByteBuffer data, int usage) {
        compilium$indexBufferSize = compilium$upload(target, data, usage, compilium$indexBufferSize);
    }

    @Unique
    private static int compilium$upload(int target, ByteBuffer data, int usage, int allocatedSize) {
        RenderSystem.assertOnRenderThread();
        if (compilium$supportedGpu == null) {
            compilium$supportedGpu = BufferUploadPolicy.supportsGpu(GL11C.glGetString(GL11C.GL_VENDOR));
        }
        int size = data.remaining();
        if (BufferUploadPolicy.canReuse(compilium$supportedGpu, usage == GL15C.GL_DYNAMIC_DRAW, allocatedSize, size)) {
            GL15C.glBufferSubData(target, 0L, data);
            return allocatedSize;
        }

        RenderSystem.glBufferData(target, data, usage);
        return size;
    }
}
