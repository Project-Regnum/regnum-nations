package dev.sakhno.regnum.nations.mixin;

import dev.sakhno.regnum.nations.kingdom.ClaimService;
import dev.sakhno.regnum.nations.kingdom.TerritoryProtectionConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
public abstract class TerritoryHopperMixin {
    @Inject(method = "ejectItems", at = @At("HEAD"), cancellable = true)
    private static void nations$protectHopperEject(Level level, BlockPos pos, HopperBlockEntity hopper, CallbackInfoReturnable<Boolean> cir) {
        if (!TerritoryProtectionConfig.entities || !(level instanceof ServerLevel server)) return;
        Direction facing = hopper.getBlockState().getValue(HopperBlock.FACING);
        if (!ClaimService.sameTerritory(server, pos, pos.relative(facing))) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "suckInItems", at = @At("HEAD"), cancellable = true)
    private static void nations$protectHopperSuck(Level level, Hopper hopper, CallbackInfoReturnable<Boolean> cir) {
        if (!TerritoryProtectionConfig.entities || !(level instanceof ServerLevel server)) return;
        BlockPos hopperPos = BlockPos.containing(hopper.getLevelX(), hopper.getLevelY(), hopper.getLevelZ());
        BlockPos sourcePos = BlockPos.containing(hopper.getLevelX(), hopper.getLevelY() + 1.0, hopper.getLevelZ());
        if (!ClaimService.sameTerritory(server, hopperPos, sourcePos)) {
            cir.setReturnValue(false);
        }
    }
}
