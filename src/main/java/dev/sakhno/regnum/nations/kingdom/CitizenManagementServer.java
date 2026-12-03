package dev.sakhno.regnum.nations.kingdom;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import dev.sakhno.regnum.nations.RegnumNations;
import dev.sakhno.regnum.nations.api.skin.CitizenSkinProvider;
import dev.sakhno.regnum.nations.networking.CitizenManagementPayloads.*;
import dev.sakhno.regnum.nations.networking.CitizenPortraits;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/** Fabric receivers run on the authenticated player's server thread. */
public final class CitizenManagementServer {
    private CitizenManagementServer() { }
    public static void initialize() {
        PayloadTypeRegistry.playC2S().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.playS2C().register(State.TYPE,State.CODEC);
        PayloadTypeRegistry.playS2C().register(CitizenPortraits.TYPE, CitizenPortraits.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,context) -> {
            var player=context.player();
            String rejected=KingdomManagementServer.gate(player,request.sequence(),request.action()!=Action.VIEW);
            State reply=rejected==null?KingdomService.get(context.server()).citizenManagement().handle(player,request):CitizenManagement.error(request.sequence(),rejected);
            if (ServerPlayNetworking.canSend(player,State.TYPE)) {
                ServerPlayNetworking.send(player,reply);
                if (!reply.entries().isEmpty() && ServerPlayNetworking.canSend(player, CitizenPortraits.TYPE)) {
                    sendPortraits(player, reply);
                }
            }
        });
    }

    private static void sendPortraits(ServerPlayer player, State reply) {
        var immediate = new ArrayList<CitizenPortraits.Portrait>();
        var pending = new ArrayList<CompletableFuture<CitizenPortraits.Portrait>>();
        for (var id : reply.entries().stream().map(Entry::player).distinct().toList()) {
            var property = textures(player, id);
            if (property != null) immediate.add(new CitizenPortraits.Portrait(id, property));
            else {
                var stored = StoredCitizenSkins.search(id);
                if (stored.isDone()) {
                    Property result = stored.getNow(null);
                    if (result != null) immediate.add(new CitizenPortraits.Portrait(id, result));
                } else pending.add(stored.thenApply(result -> result == null ? null : new CitizenPortraits.Portrait(id, result)));
            }
        }
        sendPortraits(player, reply.sequence(), immediate);
        if (pending.isEmpty()) return;
        var server = player.serverLevel().getServer();
        CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).orTimeout(3, TimeUnit.SECONDS)
                .thenRun(() -> server.execute(() -> {
                    if (server.getPlayerList().getPlayer(player.getUUID()) != player) return;
                    var stored = pending.stream().map(CompletableFuture::join).filter(java.util.Objects::nonNull).toList();
                    sendPortraits(player, reply.sequence(), stored);
                }));
    }

    private static void sendPortraits(ServerPlayer player, int sequence, List<CitizenPortraits.Portrait> portraits) {
        if (!portraits.isEmpty() && ServerPlayNetworking.canSend(player, CitizenPortraits.TYPE))
            ServerPlayNetworking.send(player, new CitizenPortraits(sequence, portraits));
    }

    private static Property textures(ServerPlayer viewer, java.util.UUID id) {
        var server = viewer.serverLevel().getServer();
        var player = server.getPlayerList().getPlayer(id);
        GameProfile profile = player == null ? null : player.getGameProfile();
        Property property = fromProfile(profile);
        if (property != null) return property;
        if (server.getProfileCache() != null) {
            property = fromProfile(server.getProfileCache().get(id).orElse(null));
            if (property != null) return property;
        }
        for (var entry : FabricLoader.getInstance().getEntrypointContainers("regnum-nations:civic-skins", CitizenSkinProvider.class)) {
            try {
                property = entry.getEntrypoint().cachedTextures(id).orElse(null);
                if (CitizenPortraits.supported(property)) return property;
            } catch (RuntimeException | LinkageError error) {
                RegnumNations.LOGGER.debug("Citizen skin provider could not supply a cached profile", error);
            }
        }
        return null;
    }

    private static Property fromProfile(GameProfile profile) {
        if (profile == null) return null;
        return profile.getProperties().get("textures").stream().filter(CitizenPortraits::supported).findFirst().orElse(null);
    }
}
