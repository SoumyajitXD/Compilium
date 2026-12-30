/*
 * Derived from ModernFix 5.28 by embeddedt (Copyright (c) 2022).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 * Modified for Compilium 1.1.0-dev.3: package relocation and unified mixin gating.
 */
package com.soumyajit.compilium.upstream.modernfix.mixin.perf.potential_spawns_alloc;

import net.minecraft.core.BlockPos;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraftforge.event.level.LevelEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/** Lazily copies the spawner list only when an event listener actually mutates it. */
@Mixin(LevelEvent.PotentialSpawns.class)
public class PotentialSpawnsMixin {
    @Shadow(remap = false) @Final @Mutable private List<MobSpawnSettings.SpawnerData> view;
    @Shadow(remap = false) @Final @Mutable private List<MobSpawnSettings.SpawnerData> list;

    @Unique
    private static final ArrayList<MobSpawnSettings.SpawnerData> MFIX_SENTINEL = new ArrayList<>(0);

    @Redirect(method = "<init>", at = @At(value = "NEW", target = "java/util/ArrayList", ordinal = 1), remap = false)
    private ArrayList<?> avoidListAlloc1() {
        return MFIX_SENTINEL;
    }

    @Redirect(method = "<init>", at = @At(value = "NEW", target = "java/util/ArrayList", ordinal = 0), remap = false)
    private ArrayList<?> avoidListAlloc2(Collection<?> c) {
        return MFIX_SENTINEL;
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/util/Collections;unmodifiableList(Ljava/util/List;)Ljava/util/List;"), remap = false)
    private List<?> avoidListAlloc3(List<?> l) {
        return null;
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void initializeSmartLists(LevelAccessor level, MobCategory category, BlockPos pos, WeightedRandomList<MobSpawnSettings.SpawnerData> oldList, CallbackInfo ci) {
        this.view = oldList.unwrap();
        this.list = null;
    }

    @Unique
    private void mfix$populateList() {
        if (this.list == null) {
            this.list = new ArrayList<>(this.view);
            this.view = Collections.unmodifiableList(this.list);
        }
    }

    @Inject(method = "addSpawnerData", at = @At("HEAD"), remap = false)
    private void populateList(MobSpawnSettings.SpawnerData data, CallbackInfo ci) {
        mfix$populateList();
    }

    @Inject(method = "removeSpawnerData", at = @At("HEAD"), remap = false)
    private void populateList(MobSpawnSettings.SpawnerData data, CallbackInfoReturnable<Boolean> cir) {
        mfix$populateList();
    }
}
