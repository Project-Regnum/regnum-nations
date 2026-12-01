package dev.sakhno.regnum.nations.client.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface InventoryLayout {
    @Accessor("leftPos") int nations$getLeft();
    @Accessor("topPos") int nations$getTop();
    @Accessor("imageWidth") int nations$getImageWidth();
}
