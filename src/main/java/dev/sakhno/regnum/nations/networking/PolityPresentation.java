package dev.sakhno.regnum.nations.networking;

import dev.sakhno.regnum.nations.RegnumNations;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Display fields for the already disclosed diplomacy page, with the original protocol intact. */
public record PolityPresentation(int sequence, List<Record> records) implements CustomPacketPayload {
    public record Record(UUID polity, String form, int color, long truceUntil) { }

    public PolityPresentation {
        records = List.copyOf(records);
        if (records.size()>InterstatePayloads.PAGE_SIZE) throw new IllegalArgumentException("Unbounded diplomacy presentation");
    }

    public static final Type<PolityPresentation> TYPE = new Type<>(RegnumNations.id("polity_presentation"));
    public static final StreamCodec<RegistryFriendlyByteBuf,PolityPresentation> CODEC=StreamCodec.of((buf,page) -> {
        buf.writeInt(page.sequence);
        buf.writeCollection(page.records,(out,r) -> {
            out.writeUUID(r.polity); out.writeUtf(r.form,24); out.writeInt(r.color); out.writeLong(r.truceUntil);
        });
    },buf -> new PolityPresentation(buf.readInt(),
            buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,InterstatePayloads.PAGE_SIZE),
                    in -> new Record(in.readUUID(),in.readUtf(24),in.readInt(),in.readLong()))));
    @Override public Type<PolityPresentation> type() { return TYPE; }
}
