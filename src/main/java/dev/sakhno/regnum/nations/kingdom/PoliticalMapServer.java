package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.RegnumNations;
import dev.sakhno.regnum.nations.networking.PoliticalMapPayloads.*;
import dev.sakhno.regnum.nations.networking.PoliticalMapPayloads;
import dev.sakhno.regnum.nations.networking.AtlasPayloads;
import java.util.*;
import java.nio.file.*;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;

/** On-demand, server-thread reads of the existing authoritative registry. */
public final class PoliticalMapServer {
    private static int radius = 32;
    private static final Map<UUID, Long> LAST_REQUEST = new HashMap<>();
    static boolean inSnapshotArea(net.minecraft.server.level.ServerPlayer player,ClaimPos pos) {
        var center=player.chunkPosition();
        return player.level().dimension().equals(pos.dimension())
                &&Math.abs((long)pos.x()-center.x)<=radius&&Math.abs((long)pos.z()-center.z)<=radius;
    }
    public static void initialize() {
        // Preserve existing server radius settings across the branding rename.
        Path config = FabricLoader.getInstance().getConfigDir().resolve("project-reigns-map.properties");
        Properties properties = new Properties();
        try {
            if (Files.exists(config)) {
                try (var input = Files.newInputStream(config)) { properties.load(input); }
            } else {
                Files.writeString(config, "# Server settings; protection changes require a restart.\nradiusChunks=32\n"
                        + "protection.explosions=true\nprotection.pistons=true\nprotection.fluids=true\n"
                        + "protection.dispensers=true\nprotection.fire=true\nprotection.entities=true\n");
            }
            radius = Math.clamp(Integer.parseInt(properties.getProperty("radiusChunks", "32")), 1, 64);
        } catch (Exception e) { RegnumNations.LOGGER.warn("Cannot read political map config; using radius 32", e); }
        TerritoryProtectionConfig.load(properties);
        PayloadTypeRegistry.playC2S().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.playS2C().register(Snapshot.TYPE, Snapshot.CODEC);
        PayloadTypeRegistry.playS2C().register(AtlasPayloads.Dungeons.TYPE, AtlasPayloads.Dungeons.CODEC);
        PayloadTypeRegistry.playS2C().register(AtlasPayloads.DungeonMarkers.TYPE, AtlasPayloads.DungeonMarkers.CODEC);
        PayloadTypeRegistry.playS2C().register(AtlasPayloads.DungeonChange.TYPE, AtlasPayloads.DungeonChange.CODEC);
        PayloadTypeRegistry.playS2C().register(AtlasPayloads.Session.TYPE, AtlasPayloads.Session.CODEC);
        PayloadTypeRegistry.playS2C().register(AtlasPayloads.Markers.TYPE, AtlasPayloads.Markers.CODEC);
        PayloadTypeRegistry.playS2C().register(AtlasPayloads.MilitaryLayer.TYPE,AtlasPayloads.MilitaryLayer.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (ServerPlayNetworking.canSend(handler.player, AtlasPayloads.Session.TYPE))
                ServerPlayNetworking.send(handler.player, new AtlasPayloads.Session(AtlasWorldIdentity.get(server)));
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> LAST_REQUEST.clear());
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> LAST_REQUEST.remove(handler.player.getUUID()));
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (request, context) -> {
            var player = context.player();
            if (player.isRemoved() || !player.isAlive()) return;
            long now = System.nanoTime();
            Long last = LAST_REQUEST.get(player.getUUID());
            if (last != null && now - last < 500_000_000L) return;
            LAST_REQUEST.put(player.getUUID(), now);
            var dimension = player.level().dimension();
            var center = player.chunkPosition();
            var cells = new ArrayList<Cell>();
            var markers = new ArrayList<AtlasPayloads.CityMarker>();
            var military=new ArrayList<AtlasPayloads.MilitaryMarker>();
            int status = 0;
            try {
                var data = KingdomService.get(context.server()).data();
                data.requireAvailable();
                int bytes=0;
                outer: for (int z = center.z - radius; z <= center.z + radius; z++) {
                    for (int x = center.x - radius; x <= center.x + radius; x++) {
                        Settlement owner=data.settlement(data.claimOwner(new ClaimPos(dimension,x,z)));
                        if (owner==null) continue;
                        Kingdom sovereign=data.sovereign(owner);
                        Cell cell=new Cell(x,z,owner.id(),owner.name().display(),PoliticalColors.rgb(data.politicalColor(owner)),owner.sovereign(),sovereign==null?"":sovereign.name().display());
                        if (cells.size()==PoliticalMapPayloads.MAX_CELLS||bytes+PoliticalMapPayloads.cellBytes(cell)>PoliticalMapPayloads.MAX_CELL_BYTES) { status=1; break outer; }
                        cells.add(cell); bytes+=PoliticalMapPayloads.cellBytes(cell);
                    }
                }
                // Only inspect owners already disclosed in this bounded political snapshot.
                var marked = new HashSet<UUID>();
                for (Cell cell : cells) {
                    if (!marked.add(cell.owner())) continue;
                    Settlement city = data.settlement(cell.owner());
                    int cx = city.obeliskPos().getX() >> 4, cz = city.obeliskPos().getZ() >> 4;
                    if (!city.dimension().equals(dimension) || Math.abs((long)cx-center.x)>radius || Math.abs((long)cz-center.z)>radius) continue;
                    Kingdom sovereign = data.sovereign(city);
                    markers.add(new AtlasPayloads.CityMarker(city.id(), city.obeliskPos(),
                            sovereign != null && sovereign.capitalSettlementId().equals(city.id())));
                }
                // Military data refers only to cities already visible in this snapshot and to participants of their war.
                if (data.warfare.available()&&data.diplomacy.available()&&PoliticalSession.allows(player)) {
                    KingdomSavedData.Polity own;
                    try { own=data.playerPolity(player.getUUID()); } catch (FoundingException ambiguous) { own=null; }
                    if (own!=null) for (UUID city:marked.stream().sorted().toList()) {
                        var occupation=data.warfare.occupation(city);
                        var objective=occupation==null?data.warfare.active(city):occupation;
                        if (objective==null||!own.id().equals(objective.attacker())&&!own.id().equals(objective.defender())) continue;
                        var attacker=data.polity(objective.attacker());
                        if (attacker==null) continue;
                        var phase=occupation!=null?AtlasPayloads.MilitaryStatus.OCCUPIED
                                :objective.state()==WarfareData.State.ACTIVE?AtlasPayloads.MilitaryStatus.ACTIVE
                                :objective.state()==WarfareData.State.PREPARING?AtlasPayloads.MilitaryStatus.PREPARING:AtlasPayloads.MilitaryStatus.PLANNED;
                        military.add(new AtlasPayloads.MilitaryMarker(city,phase,attacker.name().display(),objective.readyAt(),objective.endsAt()));
                        if (military.size()==128) break;
                    }
                }
            } catch (FoundingException e) { status = 2; }
            ServerPlayNetworking.send(player, new Snapshot(request.sequence(), dimension.location(), center.x, center.z, radius, status, List.copyOf(cells)));
            if (ServerPlayNetworking.canSend(player, AtlasPayloads.Markers.TYPE))
                ServerPlayNetworking.send(player, new AtlasPayloads.Markers(request.sequence(), dimension.location(), markers));
            if (ServerPlayNetworking.canSend(player,AtlasPayloads.MilitaryLayer.TYPE))
                ServerPlayNetworking.send(player,new AtlasPayloads.MilitaryLayer(request.sequence(),dimension.location(),military));
            // Keep the wire format and clear any markers cached by older clients.
            if (ServerPlayNetworking.canSend(player, AtlasPayloads.DungeonMarkers.TYPE)) {
                ServerPlayNetworking.send(player,
                    new AtlasPayloads.DungeonMarkers(request.sequence(), dimension.location(), true, List.of()));
            } else if (ServerPlayNetworking.canSend(player, AtlasPayloads.Dungeons.TYPE)) {
                ServerPlayNetworking.send(player, new AtlasPayloads.Dungeons(dimension.location(), List.of()));
            }
        });
    }

    static List<AtlasPayloads.DungeonMarkers> dungeonBatches(ListTag snapshot, ResourceLocation dimension, int sequence) {
        var markers = new ArrayList<AtlasPayloads.DungeonMarker>();
        String dimensionId = dimension.toString();
        for (var raw : snapshot) {
            var tag = (CompoundTag) raw;
            if (!tag.getString("Dimension").equals(dimensionId)) continue;
            markers.add(AtlasPayloads.DungeonMarker.fromTag(tag));
        }
        var batches = new ArrayList<AtlasPayloads.DungeonMarkers>();
        int start = 0;
        do {
            int end = Math.min(start + AtlasPayloads.DungeonMarkers.BATCH_SIZE, markers.size());
            batches.add(new AtlasPayloads.DungeonMarkers(sequence, dimension, end == markers.size(),
                    markers.subList(start, end)));
            start = end;
        } while (start < markers.size());
        return batches;
    }

}
