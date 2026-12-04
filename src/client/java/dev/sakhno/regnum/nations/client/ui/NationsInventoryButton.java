package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.ui.client.RegnumUi;
import dev.sakhno.regnum.ui.client.RoyalGraphics;
import dev.sakhno.regnum.ui.client.RoyalControlButton;
import dev.sakhno.regnum.nations.client.mixin.InventoryLayout;
import dev.sakhno.regnum.nations.networking.KingdomManagementPayloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;

public final class NationsInventoryButton {
    private NationsInventoryButton() { }

    public static void initialize() {
        ScreenEvents.AFTER_INIT.register((client,screen,width,height) -> {
            if (!(screen instanceof InventoryScreen inventory) || !ClientPlayNetworking.canSend(KingdomManagementPayloads.Request.TYPE)) return;
            var button=new RoyalControlButton(0,0,RegnumUi.CONTROL,Component.translatable("ui.regnum-nations.nations"),
                    RoyalGraphics.Icon.CROWN,true,b -> client.setScreen(new KingdomManagementScreen(null,inventory)));
            Screens.getButtons(inventory).add(button);
            position(inventory,button);
            ScreenEvents.beforeRender(inventory).register((current,graphics,x,y,delta) -> position(inventory,button));
        });
    }

    private static void position(InventoryScreen screen,RoyalControlButton button) {
        InventoryLayout inventory=(InventoryLayout) screen;
        int right=inventory.nations$getLeft()+inventory.nations$getImageWidth();
        int top=inventory.nations$getTop();
        if (top>=button.getHeight()+4) {
            button.setX(right-button.getWidth()-4);
            button.setY(top-button.getHeight()-2);
        } else {
            button.setX(right+2);
            button.setY(top+60);
        }
        button.visible=(screen.width>=379||!screen.getRecipeBookComponent().isVisible())
                &&button.getX()>=2&&button.getY()>=2&&button.getRight()<=screen.width-2&&button.getBottom()<=screen.height-2;
    }
}
