package net.jhjack.gameplay.speedrun;

import com.google.gson.Gson;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Map;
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
                       String station, boolean located, int x, int y, int z, int entityId) {
        public Step(int slot, String target, Routes.Action action, String subject, String product, int count,
                    String station, boolean located, int x, int y, int z) {
            this(slot, target, action, subject, product, count, station, located, x, y, z, 0);
        }

        Step unlocated() { return new Step(slot, target, action, subject, product, count, station, false, 0, 0, 0); }

        Step withEntity(int id) {
            return id == 0 ? this : new Step(slot, target, action, subject, product, count, station, located, x, y, z, id);
        }

        static Step of(RunPlanner.Hint hint) {
            var pos = hint.pos();
            return new Step(hint.slot(), hint.target(), hint.action(), hint.subject(), hint.product(),
                    hint.count(), hint.station(), pos != null, pos == null ? 0 : pos.getX(),
                    pos == null ? 0 : pos.getY(), pos == null ? 0 : pos.getZ());
        }
    }
    public record Need(String key, int wanted, int held) {}
    /** One card's ingredient requirement. The path runs from the stack towards its objective. */
    public record Reason(int slot, String title, String icon, int count, List<String> path, List<Integer> counts) {
        public Reason {
            path = List.copyOf(path);
            if (counts == null || counts.size() != path.size()) {
                // v2 servers only provided the quantity of the hovered input.
                var steps = new java.util.ArrayList<Integer>(path.size());
                for (int i = 0; i < path.size(); i++) steps.add(i == 0 ? count : 0);
                counts = List.copyOf(steps);
            } else counts = List.copyOf(counts);
        }
        public Reason(int slot, String title, String icon, int count, List<String> path) {
            this(slot, title, icon, count, path, null);
        }
    }
    /** Use the original objective kind. A some_of with one pick left is still a grid. */
    public enum Preview { ITEM, STACK, GRID }
    public record Tile(int slot, String title, String icon, int remaining, List<Step> steps, List<Need> needs,
                       Preview preview) {
        public Tile {
            if (preview == null) { // Old snapshots have only the number of picks left.
                preview = needs == null || needs.size() <= 1 ? Preview.ITEM
                        : remaining == 1 ? Preview.STACK : Preview.GRID;
            }
        }
        public Tile(int slot, String title, String icon, int remaining, List<Step> steps, List<Need> needs) {
            this(slot, title, icon, remaining, steps, needs, null);
        }
    }
    public record Frame(int revision, int focus, @Nullable Step current, String title, List<Tile> tiles,
                        Map<String, Integer> useful, int disabled, boolean restricted, int completed,
                        boolean reuseUseful, int version, int relatedSlots, String icon,
                        Map<String, List<Reason>> reasons, List<Step> nearby, boolean watching) {
        private static final int ALL_SLOTS = (1 << 25) - 1;
        public Frame {
            useful = useful == null || restricted ? Map.of() : Map.copyOf(useful);
            reasons = reasons == null || restricted ? Map.of() : Map.copyOf(reasons);
            nearby = nearby == null || restricted || current == null ? List.of() : List.copyOf(nearby);
            if (restricted) { tiles = List.of(); disabled = 0; }
            icon = icon == null || current == null || restricted ? "" : icon;
            // Old summaries only identify the owner. Never inherit the previous
            // hint's associations when the inventory itself can be reused.
            relatedSlots = restricted || current == null || current.slot() < 1 || current.slot() > 25
                    ? 0 : (relatedSlots | 1 << (current.slot() - 1)) & ALL_SLOTS & ~disabled;
        }
        public Frame(int revision, int focus, @Nullable Step current, String title, List<Tile> tiles,
                     Map<String, Integer> useful, int disabled, boolean restricted, int completed,
                     boolean reuseUseful, int version, int relatedSlots, String icon) {
            this(revision, focus, current, title, tiles, useful, disabled, restricted, completed,
                    reuseUseful, version, relatedSlots, icon, Map.of(), List.of(), false);
        }
        public Frame(int revision, int focus, @Nullable Step current, String title, List<Tile> tiles,
                     Map<String, Integer> useful, int disabled, boolean restricted, int completed,
                     boolean reuseUseful, int version) {
            this(revision, focus, current, title, tiles, useful, disabled, restricted, completed,
                    reuseUseful, version, 0, "");
        }
        public Frame(int revision, int focus, @Nullable Step current, String title, List<Tile> tiles) {
            this(revision, focus, current, title, tiles, Map.of(), 0, false, 0, false, 1);
        }
        public static final Frame EMPTY = new Frame(0, 0, null, "", List.of());
        public boolean enhanced() { return version >= 2 && !restricted; }
        public boolean disabled(int slot) { return slot > 0 && slot <= 25 && (disabled & (1 << (slot - 1))) != 0; }
        public boolean highlightsSlot(int slot) {
            return slot > 0 && slot <= 25 && (relatedSlots & (1 << (slot - 1))) != 0;
        }

        // Outside stock can fill a live shortage without making a carried
        // alternative blink as the runner crosses a block-scan boundary.
        public String externalRequest() {
            if (restricted || current == null || !current.located()) return "";
            return switch (current.action()) {
                case MINE, COLLECT, TAKE, PICK_UP -> current.product();
                default -> "";
            };
        }

        Frame summary(boolean reuse) {
            return new Frame(revision, focus, current, title, List.of(), reuse ? Map.of() : useful, disabled,
                    restricted, completed, reuse, version, relatedSlots, icon, reuse ? Map.of() : reasons, nearby, watching);
        }
        Frame spectator() {
            return new Frame(revision, focus, current, title, List.of(), useful, disabled,
                    restricted, completed, false, version, relatedSlots, icon, reasons, nearby, true);
        }
        public Frame restored(Frame previous) {
            return !reuseUseful ? this : new Frame(revision, focus, current, title, tiles, previous.useful,
                    disabled, restricted, completed, false, version, relatedSlots, icon, previous.reasons, nearby, watching);
        }
        Frame legacy() {
            // The 0.1.25 client highlights any located block and has no restricted-mode switch.
            var step = restricted && current != null ? current.unlocated() : current;
            return new Frame(revision, focus, step, title, tiles, Map.of(), 0, restricted, 0, false, 1, 0, icon);
        }
    }

    public record Enhanced(boolean open, String content) implements CustomPacketPayload {
        public static final Type<Enhanced> TYPE = new Type<>(id("guide_v2"));
        static final StreamCodec<ByteBuf, Enhanced> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Enhanced::open, ByteBufCodecs.stringUtf8(120000), Enhanced::content, Enhanced::new);
        @Override public Type<Enhanced> type() { return TYPE; }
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
        public static final int TOGGLE = -100;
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

    /** Read-only query. A usage index always refers to the server's own inventory snapshot. */
    public record Inspect(int serial, String key, int count, int index, int reasonHash, int choice)
            implements CustomPacketPayload {
        public static final Type<Inspect> TYPE = new Type<>(id("inspect_v1"));
        static final StreamCodec<ByteBuf, Inspect> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Inspect::serial, ByteBufCodecs.stringUtf8(256), Inspect::key,
                ByteBufCodecs.VAR_INT, Inspect::count, ByteBufCodecs.VAR_INT, Inspect::index,
                ByteBufCodecs.INT, Inspect::reasonHash, ByteBufCodecs.VAR_INT, Inspect::choice, Inspect::new);
        @Override public Type<Inspect> type() { return TYPE; }
    }

    public record TreeReply(int serial, String json) implements CustomPacketPayload {
        public static final Type<TreeReply> TYPE = new Type<>(id("tree_v1"));
        static final StreamCodec<ByteBuf, TreeReply> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, TreeReply::serial, ByteBufCodecs.stringUtf8(65000), TreeReply::json, TreeReply::new);
        @Override public Type<TreeReply> type() { return TYPE; }
        public RecipeTree tree() { return GSON.fromJson(json, RecipeTree.class); }
    }

    static void reply(ServerPlayer player, Inspect request, @Nullable RecipeTree tree) {
        String data = tree == null ? "" : GSON.toJson(tree);
        ServerPlayNetworking.send(player, new TreeReply(request.serial(), data.length() > 65000 ? "" : data));
    }

    /** Client controls for route planning. Sound settings never leave the client. */
    public record UpgradePreference(boolean enabled) implements CustomPacketPayload {
        public static final Type<UpgradePreference> TYPE = new Type<>(id("guide_upgrades_v1"));
        static final StreamCodec<ByteBuf, UpgradePreference> CODEC =
                ByteBufCodecs.BOOL.map(UpgradePreference::new, UpgradePreference::enabled);
        @Override public Type<UpgradePreference> type() { return TYPE; }
    }

    public record CollectPreference(boolean collectFirst) implements CustomPacketPayload {
        public static final Type<CollectPreference> TYPE = new Type<>(id("guide_collect_v1"));
        static final StreamCodec<ByteBuf, CollectPreference> CODEC =
                ByteBufCodecs.BOOL.map(CollectPreference::new, CollectPreference::collectFirst);
        @Override public Type<CollectPreference> type() { return TYPE; }
    }

    public record FullCraftPreference(boolean fullCraft) implements CustomPacketPayload {
        public static final Type<FullCraftPreference> TYPE = new Type<>(id("guide_full_craft_v1"));
        static final StreamCodec<ByteBuf, FullCraftPreference> CODEC =
                ByteBufCodecs.BOOL.map(FullCraftPreference::new, FullCraftPreference::fullCraft);
        @Override public Type<FullCraftPreference> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Enhanced.TYPE, Enhanced.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(TreeReply.TYPE, TreeReply.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Inspect.TYPE, Inspect.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Inspect.TYPE,
                (request, ctx) -> Speedrun.inspect(ctx.player(), request));
        PayloadTypeRegistry.serverboundPlay().register(Pick.TYPE, Pick.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(UpgradePreference.TYPE, UpgradePreference.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CollectPreference.TYPE, CollectPreference.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(FullCraftPreference.TYPE, FullCraftPreference.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(FullCraftPreference.TYPE,
                (packet, ctx) -> Speedrun.setFullCraft(ctx.player(), packet.fullCraft()));
        ServerPlayNetworking.registerGlobalReceiver(CollectPreference.TYPE,
                (packet, ctx) -> Speedrun.setCollectFirst(ctx.player(), packet.collectFirst()));
        ServerPlayNetworking.registerGlobalReceiver(UpgradePreference.TYPE,
                (packet, ctx) -> Speedrun.setUpgradePreference(ctx.player(), packet.enabled()));
        ServerPlayNetworking.registerGlobalReceiver(Pick.TYPE,
                (request, ctx) -> Speedrun.choose(ctx.player(), request));
    }

    private static Identifier id(String name) { return Identifier.fromNamespaceAndPath(GameplayMod.MOD_ID, name); }

    static List<String> payloads(Frame frame) {
        String json = GSON.toJson(frame);
        if (json.length() <= 119000) return List.of(json);
        if (frame.reasons.isEmpty()) return List.of();
        // Large composite boards can fit the menu and the Shift explanations
        // separately. Deliver the latter first, then reuse them in the menu.
        var inventory = GSON.toJson(frame.summary(false));
        boolean separate = inventory.length() <= 119000;
        var menu = new Frame(frame.revision, frame.focus, frame.current, frame.title, frame.tiles,
                separate ? Map.of() : frame.useful, frame.disabled, frame.restricted, frame.completed,
                separate, frame.version, frame.relatedSlots, frame.icon, Map.of(), frame.nearby, frame.watching);
        json = GSON.toJson(menu);
        if (json.length() > 119000) return List.of();
        // Never lose the task itself if the explanations alone exceed the limit.
        return separate ? List.of(inventory, json) : List.of(json);
    }

    static boolean send(ServerPlayer player, Frame frame, boolean open) {
        boolean enhanced = ServerPlayNetworking.canSend(player, Enhanced.TYPE);
        if (!enhanced && !ServerPlayNetworking.canSend(player, State.TYPE)) return false;
        var packets = payloads(enhanced ? frame : frame.legacy());
        for (int i = 0; i < packets.size(); i++) {
            boolean show = open && i == packets.size() - 1;
            String json = packets.get(i);
            ServerPlayNetworking.send(player, enhanced ? new Enhanced(show, json) : new State(show, json));
        }
        return !packets.isEmpty();
    }
}
