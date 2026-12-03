package dev.sakhno.regnum.nations.client.ui;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import dev.sakhno.regnum.nations.networking.CitizenPortraits;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;

/** Reuses player-list and vanilla texture loading, including provider-supplied profile properties. */
public final class CitizenFaces {
    private static final int CAPACITY = 256;
    private static final long RETRY_MS = 60_000;
    private static final LinkedHashMap<UUID, Face> FACES = new LinkedHashMap<>(32, .75f, true);
    private record Face(Property property, CompletableFuture<PlayerSkin> skin, long requestedAt) { }

    private CitizenFaces() { }

    public static void initialize() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> FACES.clear());
    }

    static void accept(CitizenPortraits reply) {
        for (var portrait : reply.portraits()) {
            if (CitizenPortraits.supported(portrait.textures())) load(portrait.player(), portrait.textures());
        }
    }

    static void draw(GuiGraphics graphics, UUID player, int x, int y, int size) {
        var connection = Minecraft.getInstance().getConnection();
        var fallback = DefaultPlayerSkin.get(player);
        var live = connection == null ? null : connection.getPlayerInfo(player);
        if (live != null) {
            for (Property property : live.getProfile().getProperties().get("textures")) {
                if (CitizenPortraits.supported(property)) {
                    load(player, property);
                    break;
                }
            }
            PlayerSkin skin = live.getSkin();
            if (!skin.texture().equals(fallback.texture())) fallback = skin;
        }
        Face face = FACES.get(player);
        PlayerSkin skin = face == null ? fallback : face.skin().getNow(fallback);
        if (skin.texture().equals(DefaultPlayerSkin.get(player).texture())) skin = fallback;
        PlayerFaceRenderer.draw(graphics, skin, x, y, size);
    }

    private static void load(UUID player, Property property) {
        Face current = FACES.get(player);
        long now = System.currentTimeMillis();
        if (current != null && current.property().equals(property)) {
            if (now - current.requestedAt() < RETRY_MS || !current.skin().isDone()
                    || !current.skin().getNow(DefaultPlayerSkin.get(player)).texture().equals(DefaultPlayerSkin.get(player).texture())) return;
        }
        var profile = new GameProfile(player, "");
        profile.getProperties().put("textures", property);
        // getOrLoad unpacks the supplied property and uses the native texture cache. It does not fetch a profile.
        var skin = Minecraft.getInstance().getSkinManager().getOrLoad(profile).exceptionally(error -> DefaultPlayerSkin.get(player));
        FACES.put(player, new Face(property, skin, now));
        if (FACES.size() > CAPACITY) FACES.pollFirstEntry();
    }
}
