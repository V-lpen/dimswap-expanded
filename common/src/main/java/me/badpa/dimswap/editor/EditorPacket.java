package me.badpa.dimswap.editor;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * One chunk of an editor message. Messages are JSON objects, sent as UTF-8 split into chunks of at
 * most {@link EditorWire#CHUNK} bytes (a client→server custom payload may not exceed 32 KiB).
 * The same record travels both ways; the two directions are separate payload types so each loader
 * can register them as optional (a client or server without DimSwap simply doesn't have them).
 */
public record EditorPacket(boolean toClient, long session, int part, int parts, byte[] data) implements CustomPacketPayload {
    public static final Type<EditorPacket> S2C = new Type<>(ResourceLocation.fromNamespaceAndPath("dimswap", "editor_s2c"));
    public static final Type<EditorPacket> C2S = new Type<>(ResourceLocation.fromNamespaceAndPath("dimswap", "editor_c2s"));

    public static final StreamCodec<FriendlyByteBuf, EditorPacket> S2C_CODEC =
            CustomPacketPayload.codec(EditorPacket::write, b -> read(b, true));
    public static final StreamCodec<FriendlyByteBuf, EditorPacket> C2S_CODEC =
            CustomPacketPayload.codec(EditorPacket::write, b -> read(b, false));

    private void write(FriendlyByteBuf b) {
        b.writeLong(session);
        b.writeVarInt(part);
        b.writeVarInt(parts);
        b.writeByteArray(data);
    }

    private static EditorPacket read(FriendlyByteBuf b, boolean toClient) {
        return new EditorPacket(toClient, b.readLong(), b.readVarInt(), b.readVarInt(), b.readByteArray(EditorWire.CHUNK));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return toClient ? S2C : C2S;
    }
}
