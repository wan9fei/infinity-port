package net.jhjack.gameplay.speedrun;

import com.google.gson.Gson;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.jhjack.gameplay.GameplayMod;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/** Ordinary HUD updates contain just the top hint. The detailed card is sent only while requested. */
public final class SpeedWire {
    private static final Gson GSON = new Gson();
    private SpeedWire() {}

    public record Step(int slot, String target, Routes.Action action, String subject, String product, int count,
                       String station, boolean located, int x, int y, int z) {
        static Step of(RunPlanner.Hint hint) {
            var pos = hint.pos();
            return new Step(hint.slot(), hint.target(), hint.action(), hint.subject(), hint.product(),
                    hint.count(), hint.station(), pos != null, pos == null ? 0 : pos.getX(),
                    pos == null ? 0 : pos.getY(), pos == null ? 0 : pos.getZ());
        }
    }
    public record Need(String key, int wanted, int held) {}
    public record Tile(int slot, String title, String icon, int remaining, List<Step> steps, List<Need> needs) {}
    public record Frame(int revision, int focus, @Nullable Step current, String title, List<Tile> tiles) {
        public static final Frame EMPTY = new Frame(0, 0, null, "", List.of());
        Frame summary() { return new Frame(revision, focus, current, title, List.of()); }
    }

    public record State(boolean open, String content) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("guide_v1"));
        static final StreamCodec<ByteBuf, State> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, State::open, ByteBufCodecs.stringUtf8(120000), State::content, State::new);
        public Frame frame() { return GSON.fromJson(content, Frame.class); }
        @Override public Type<State> type() { return TYPE; }
    }
    /** A client can only select a slot and an action included in its last issued snapshot. */
    public record Pick(int revision, int slot, int option) implements CustomPacketPayload {
        // -1 selects the whole tile, nonnegative numbers select an action. All other
        // values index the needs in the same server-issued snapshot, never an item ID.
        public static int need(int index) { return -2 - index; }
        static boolean valid(Tile tile, int option) {
            return option >= -1 - tile.needs().size() && option < tile.steps().size();
        }

        public static final Type<Pick> TYPE = new Type<>(id("guide_select_v1"));
        static final StreamCodec<ByteBuf, Pick> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Pick::revision, ByteBufCodecs.VAR_INT, Pick::slot,
                ByteBufCodecs.VAR_INT, Pick::option, Pick::new);
        @Override public Type<Pick> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Pick.TYPE, Pick.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Pick.TYPE,
                (request, ctx) -> Speedrun.choose(ctx.player(), request));
    }

    private static Identifier id(String name) { return Identifier.fromNamespaceAndPath(GameplayMod.MOD_ID, name); }

    static boolean send(ServerPlayer player, Frame frame, boolean open) {
        if (!ServerPlayNetworking.canSend(player, State.TYPE)) return false;
        String json = GSON.toJson(frame);
        if (json.length() > 119000) return false;
        ServerPlayNetworking.send(player, new State(open, json));
        return true;
    }
}
