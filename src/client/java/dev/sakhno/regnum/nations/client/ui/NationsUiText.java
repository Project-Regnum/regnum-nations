package dev.sakhno.regnum.nations.client.ui;

import net.minecraft.network.chat.Component;

final class NationsUiText {
    private NationsUiText() { }

    static Component royal(String key, Object... args) {
        return Component.translatable("royal_ui.regnum-nations." + key, args);
    }
}
