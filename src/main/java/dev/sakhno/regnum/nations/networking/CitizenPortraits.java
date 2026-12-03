package dev.sakhno.regnum.nations.networking;

import com.mojang.authlib.properties.Property;
import dev.sakhno.regnum.nations.RegnumNations;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** An optional sidecar to the authorized citizen page. Existing citizenship packets are unchanged. */
public record CitizenPortraits(int sequence, List<Portrait> portraits) implements CustomPacketPayload {
    private static final int MAX_VALUE = 8192;
    private static final int MAX_SIGNATURE = 1024;

    public record Portrait(UUID player, Property textures) { }

    public CitizenPortraits {
        portraits = List.copyOf(portraits);
        if (portraits.size() > CitizenManagementPayloads.PAGE_SIZE) throw new IllegalArgumentException("Unbounded portrait page");
    }

    public static boolean supported(Property property) {
        return property != null && property.name().equals("textures") && !property.value().isBlank()
                && property.value().length() <= MAX_VALUE
                && (property.signature() == null || property.signature().length() <= MAX_SIGNATURE);
    }

    public static final Type<CitizenPortraits> TYPE = new Type<>(RegnumNations.id("citizen_portraits"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CitizenPortraits> CODEC = StreamCodec.of((buf, payload) -> {
        buf.writeInt(payload.sequence);
        buf.writeCollection(payload.portraits, (b, p) -> {
            b.writeUUID(p.player);
            b.writeUtf(p.textures.value(), MAX_VALUE);
            b.writeNullable(p.textures.signature(), (out, signature) -> out.writeUtf(signature, MAX_SIGNATURE));
        });
    }, buf -> new CitizenPortraits(buf.readInt(), buf.readCollection(FriendlyByteBuf.limitValue(java.util.ArrayList::new, CitizenManagementPayloads.PAGE_SIZE),
            b -> new Portrait(b.readUUID(), new Property("textures", b.readUtf(MAX_VALUE), b.readNullable(in -> in.readUtf(MAX_SIGNATURE)))))));
    @Override public Type<CitizenPortraits> type() { return TYPE; }
}
