package net.jhjack.gameplay.tutorial;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server to client only. Material counts and captions come from the bundled lesson. */
public record GuidePacket(int stage, int seconds, boolean open) implements CustomPacketPayload {
    public static final int OUTSIDE = -1, BUSY = -2, WAITING = -3;
    public static final Type<GuidePacket> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("infinity_gameplay", "field_guide_v1"));
    static final StreamCodec<ByteBuf, GuidePacket> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GuidePacket::stage, ByteBufCodecs.VAR_INT, GuidePacket::seconds,
            ByteBufCodecs.BOOL, GuidePacket::open, GuidePacket::new);
    @Override public Type<GuidePacket> type() { return TYPE; }
}
