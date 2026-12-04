package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.ui.client.RoyalConfirmationScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Shared confirmation used for Nations and treasury actions. */
public final class NationsConfirmationScreen extends RoyalConfirmationScreen {
    public NationsConfirmationScreen(Screen parent, Component title, Component explanation, boolean destructive, Runnable confirmed) {
        super(parent, title, explanation, destructive, confirmed);
    }
}
