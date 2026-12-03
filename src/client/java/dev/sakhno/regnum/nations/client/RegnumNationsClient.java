package dev.sakhno.regnum.nations.client;

import dev.sakhno.regnum.nations.client.ui.PoliticalMapScreen;
import dev.sakhno.regnum.nations.client.ui.KingdomManagementScreen;
import dev.sakhno.regnum.nations.client.ui.KingdomFoundingScreen;
import dev.sakhno.regnum.nations.networking.AtlasPayloads;
import dev.sakhno.regnum.nations.networking.KingdomManagementPayloads;
import dev.sakhno.regnum.nations.networking.PoliticalMapPayloads.Snapshot;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;

public class RegnumNationsClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.GovernancePage.TYPE,(page,context) ->
                context.client().setScreen(new dev.sakhno.regnum.nations.client.ui.GovernanceScreen(page,context.client().screen)));
        dev.sakhno.regnum.nations.api.client.v1.EconomyUi.initialize();
        ObeliskRenderer.initialize();
        dev.sakhno.regnum.nations.client.ui.NationsInventoryButton.initialize();
        dev.sakhno.regnum.nations.client.heraldry.HeraldryClient.initialize();
        dev.sakhno.regnum.nations.client.terrain.AtlasTerrain.initialize();
        ClientPlayNetworking.registerGlobalReceiver(AtlasPayloads.Dungeons.TYPE, (payload, context) -> {
            if (context.client().screen instanceof PoliticalMapScreen map) map.acceptDungeons(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(AtlasPayloads.DungeonMarkers.TYPE, (payload, context) -> {
            if (context.client().screen instanceof PoliticalMapScreen map) map.acceptDungeonMarkers(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(AtlasPayloads.DungeonChange.TYPE, (payload, context) -> {
            if (context.client().screen instanceof PoliticalMapScreen map) map.dungeonsChanged(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.AtlasPayloads.Session.TYPE,
                (payload, context) -> dev.sakhno.regnum.nations.client.terrain.diorama.MapSession.setWorld(payload.world()));
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.AtlasPayloads.Markers.TYPE,
                (payload, context) -> {
                    if (context.client().screen instanceof PoliticalMapScreen map) map.acceptMarkers(payload);
                });
        ClientPlayNetworking.registerGlobalReceiver(AtlasPayloads.MilitaryLayer.TYPE,(payload,context) -> {
            if (context.client().screen instanceof PoliticalMapScreen map) map.acceptMilitary(payload);
        });
        var key = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.project-reigns.map", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, "category.project-reigns"));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while(key.consumeClick()) if(client.player != null && client.screen == null) client.setScreen(new PoliticalMapScreen());
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.ObeliskRelocationPayloads.Reply.TYPE,(payload,context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.ObeliskRelocationScreen screen) screen.accept(payload);
        });
        dev.sakhno.regnum.nations.client.ui.CitizenFaces.initialize();
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.CitizenPortraits.TYPE, (payload, context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.CitizenManagementScreen screen) screen.acceptPortraits(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.CitizenManagementPayloads.State.TYPE,(payload,context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.CitizenManagementScreen screen) screen.accept(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.KingdomAdministrationPayloads.State.TYPE,(payload,context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.KingdomAdministrationScreen screen) screen.accept(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.InterstatePayloads.State.TYPE,(payload,context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.DiplomacyScreen screen) screen.accept(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.PolityPresentation.TYPE,(payload,context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.DiplomacyScreen screen) screen.acceptPresentation(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.InterstatePayloads.Profile.TYPE,(payload,context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.DiplomacyScreen screen) screen.acceptProfile(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.WarfarePayloads.Snapshot.TYPE,(payload,context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.WarfareScreen screen) screen.accept(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.TerritoryPayloads.State.TYPE,(payload,context) -> {
            if (context.client().screen instanceof dev.sakhno.regnum.nations.client.ui.TerritoryScreen screen) screen.accept(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(KingdomManagementPayloads.OverviewDetails.TYPE,(payload,context) -> {
            if (context.client().screen instanceof KingdomManagementScreen menu) menu.acceptOverview(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(KingdomManagementPayloads.State.TYPE, (payload, context) -> {
            var client = context.client();
            if (client.player == null || client.level == null) return;
            if (payload.intent() == KingdomManagementPayloads.INVALIDATE) {
                // A confirmation must not hide an authority or objective invalidation.
                if (client.screen instanceof dev.sakhno.regnum.nations.client.ui.NationsConfirmationScreen confirmation) confirmation.onClose();
                if (client.screen instanceof dev.sakhno.regnum.nations.client.ui.TerritoryScreen territory) territory.invalidate();
                else if (client.screen instanceof dev.sakhno.regnum.nations.client.ui.EconomyScreen economy) economy.invalidate();
                else if (client.screen instanceof KingdomManagementScreen menu) menu.invalidate();
                else if (client.screen instanceof PoliticalMapScreen map) map.invalidate();
                else if (client.screen instanceof dev.sakhno.regnum.nations.client.ui.KingdomAdministrationScreen screen) screen.invalidate();
                else if (client.screen instanceof dev.sakhno.regnum.nations.client.ui.DiplomacyScreen screen) screen.invalidate();
                else if (client.screen instanceof dev.sakhno.regnum.nations.client.ui.WarfareScreen screen) screen.invalidate();
                else if (client.screen instanceof dev.sakhno.regnum.nations.client.ui.CitizenManagementScreen screen) screen.invalidate();
                else if (client.screen instanceof dev.sakhno.regnum.nations.client.ui.HeraldryScreen screen) screen.invalidate();
            } else if (payload.intent() == KingdomManagementPayloads.OPEN_FOUNDING || payload.intent() == KingdomManagementPayloads.OPEN_CITY_FOUNDING) {
                client.setScreen(new KingdomFoundingScreen(payload.obelisk(),payload.intent()==KingdomManagementPayloads.OPEN_CITY_FOUNDING));
            } else if (payload.intent() == KingdomManagementPayloads.OPEN_MENU || payload.intent() == KingdomManagementPayloads.OPEN_CITY_MENU) {
                client.setScreen(new KingdomManagementScreen(payload));
            } else if (client.screen instanceof KingdomFoundingScreen founding) founding.accept(payload);
            else if (client.screen instanceof KingdomManagementScreen menu) menu.accept(payload);
            else if (client.screen instanceof PoliticalMapScreen map) map.acceptManagement(payload);
        });
        ClientPlayNetworking.registerGlobalReceiver(Snapshot.TYPE, (payload, context) -> {
            if(context.client().screen instanceof PoliticalMapScreen map) map.accept(payload);
        });
    }
}
