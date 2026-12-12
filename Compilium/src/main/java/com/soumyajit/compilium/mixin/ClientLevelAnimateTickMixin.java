package com.soumyajit.compilium.mixin;

import com.soumyajit.compilium.optimization.AmbientTickBudget;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Adaptive budget scaler for ClientLevel.animateTick's 667-iteration ambient particle loop. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelAnimateTickMixin {
    @ModifyConstant(method = "animateTick", constant = @Constant(intValue = 667))
    private int compilium$scaleAnimateTickIterations(int original) {
        return AmbientTickBudget.effectiveIterations(original);
    }
}
