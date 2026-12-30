/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.3: package relocation, MixinExtras 0.3.5 WrapOperation, and unified mixin gating.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.skip_enclosed_water_ticks;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.Shapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Skips post-generation fluid ticks for water source blocks completely enclosed by full blocks or water. */
@Mixin(LevelChunk.class)
public class LevelChunkMixin {
    @WrapOperation(
            method = "postProcessGeneration",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V")
    )
    private void mfix$skipEnclosedWater(FluidState state, Level level, BlockPos pos, Operation<Void> original) {
        if (!mfix$isEnclosedWaterSource(level, pos, state)) {
            original.call(state, level, pos);
        }
    }

    @Unique
    private static boolean mfix$isEnclosedWaterSource(Level level, BlockPos pos, FluidState state) {
        if (state.getType() != Fluids.WATER) {
            return false;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        cursor.setWithOffset(pos, Direction.DOWN);
        BlockState below = level.getBlockState(cursor);
        FluidState belowFluid = below.getFluidState();
        boolean belowRefuses = !belowFluid.canBeReplacedWith(level, cursor, Fluids.WATER, Direction.DOWN)
                && !belowFluid.canBeReplacedWith(level, cursor, Fluids.FLOWING_WATER, Direction.DOWN);
        if (!belowRefuses && !mfix$isFullBlock(level, cursor, below)) {
            return false;
        }
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            cursor.setWithOffset(pos, direction);
            BlockState side = level.getBlockState(cursor);
            if (side.getFluidState().getType() != Fluids.WATER && !mfix$isFullBlock(level, cursor, side)) {
                return false;
            }
        }
        return true;
    }

    @Unique
    private static boolean mfix$isFullBlock(Level level, BlockPos pos, BlockState state) {
        return state.getCollisionShape(level, pos) == Shapes.block();
    }
}
