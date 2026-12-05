package dev.sakhno.regnum.nations.mixin;

import dev.sakhno.regnum.nations.kingdom.TerritoryProtection;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockAttachedEntity.class)
public abstract class TerritoryHangingEntityMixin {
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void nations$protectHanging(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (!TerritoryProtection.entityDamageAllowed((Entity)(Object)this, source)) {
            cir.setReturnValue(false);
        }
    }
}
