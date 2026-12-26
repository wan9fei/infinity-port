package net.jhjack.gameplay.tutorial;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.game.GameActivity;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Public field guide and a private practice row in a shared observation gallery. */
public final class Tutorial {
    private record Home(ResourceKey<Level> level, Vec3 pos, float yaw, float pitch) {
        static final Codec<Home> CODEC = RecordCodecBuilder.create(b -> b.group(
                Level.RESOURCE_KEY_CODEC.fieldOf("level").forGetter(Home::level),
                Vec3.CODEC.fieldOf("pos").forGetter(Home::pos),
                Codec.FLOAT.fieldOf("yaw").forGetter(Home::yaw),
                Codec.FLOAT.fieldOf("pitch").forGetter(Home::pitch)).apply(b, Home::new));
    }
    // The return position travels in the player's own save, including disconnects.
    private static final AttachmentType<Home> HOME = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("infinity_gameplay", "practice_origin"), Home.CODEC);
    private static final Map<UUID, Integer> waiting = new HashMap<>();
    private static final Map<UUID, Practice> active = new HashMap<>();
    private static final Set<UUID> returning = new HashSet<>();
    private static Integer floor;
    private Tutorial() {}

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(GuidePacket.TYPE, GuidePacket.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(Tutorial::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            waiting.clear();
            active.clear();
            returning.clear();
            floor = null;
            TutorialWorld.reset();
        });
        // Some integrations (notably Carpet) load saved attachments after JOIN.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                returning.add(handler.player.getUUID()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.player.getUUID();
            active.remove(id);
            returning.remove(id);
            if (waiting.remove(id) != null && waiting.isEmpty()) TutorialWorld.release(server);
        });
        // Stations are real blocks. All exercise inventory is virtual and per player.
        UseBlockCallback.EVENT.register((user, level, hand, hit) -> {
            if (!TutorialWorld.KEY.equals(level.dimension())) return InteractionResult.PASS;
            if (user instanceof ServerPlayer p && hand == InteractionHand.MAIN_HAND)
                touch(p, hit.getBlockPos());
            return InteractionResult.SUCCESS;
        });
        AttackBlockCallback.EVENT.register((user, level, hand, pos, face) ->
                TutorialWorld.KEY.equals(level.dimension()) ? InteractionResult.FAIL : InteractionResult.PASS);
        PlayerBlockBreakEvents.BEFORE.register((level, user, pos, state, entity) ->
                !TutorialWorld.KEY.equals(level.dimension()));
        UseItemCallback.EVENT.register((user, level, hand) ->
                TutorialWorld.KEY.equals(level.dimension()) ? InteractionResult.FAIL : InteractionResult.PASS);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayer p && TutorialWorld.isTutorial(p.level())));
    }

    public static void commands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(guideCommand());
        dispatcher.register(practiceCommand());
    }

    public static LiteralArgumentBuilder<CommandSourceStack> guideCommand() {
        return Commands.literal("guide").executes(ctx -> {
            var p = ctx.getSource().getPlayerOrException();
            if (!send(p, true)) {
                say(p, "左上看 5×5 卡，默认按 Y 查看条件。横、竖或对角连满一条线，按本局规则计胜。");
                say(p, "一队一人操作，其余队友旁观。交接前收好物资，用 /tm 告诉下棒还差什么。");
                say(p, "输入 /tutorial 练习一条线。安装配套客户端后可查看图解。");
            }
            return 1;
        });
    }

    public static LiteralArgumentBuilder<CommandSourceStack> practiceCommand() {
        return Commands.literal("tutorial").executes(c -> start(c.getSource().getPlayerOrException()))
                .then(Commands.literal("leave").executes(c -> leave(c.getSource().getPlayerOrException())))
                .then(Commands.literal("hint").executes(c -> hint(c.getSource().getPlayerOrException())))
                .then(Commands.literal("restart").executes(c -> {
                    var p = c.getSource().getPlayerOrException();
                    if (TutorialWorld.isTutorial(p.level()) && active.containsKey(p.getUUID())) {
                        active.put(p.getUUID(), new Practice());
                        orient(p, 0.5, 9.5, 180);
                        send(p, false);
                        return hint(p);
                    }
                    return start(p);
                }));
    }

    private static int start(ServerPlayer p) {
        UUID id = p.getUUID();
        if (active.containsKey(id) || waiting.containsKey(id)) return hint(p);
        if (GameActivity.inGame()) return say(p, "正式对局中请先看 /guide，结算后再来练习。");
        if (p.isPassenger() || p.isSleeping() || !p.isAlive() || p.isSpectator() || p.isFallFlying())
            return say(p, "请先下坐骑、离开旁观模式并安全落地。");
        if (TutorialWorld.isTutorial(p.level()) || ((AttachmentTarget) p).hasAttached(HOME)) return leave(p);
        waiting.put(id, p.level().getServer().getTickCount());
        say(p, "正在准备浮岛练习场，输入 /tutorial leave 可取消。");
        return 1;
    }

    private static int hint(ServerPlayer p) {
        Practice state = active.get(p.getUUID());
        if (state != null) say(p, state.hint());
        else say(p, waiting.containsKey(p.getUUID()) ? "正在加载练习场，/tutorial leave 取消。"
                : "输入 /guide 看图解，/tutorial 进入练习场。");
        return 1;
    }

    private static void tick(MinecraftServer server) {
        if (active.isEmpty() && waiting.isEmpty() && returning.isEmpty()) return;
        for (UUID id : Set.copyOf(returning)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            returning.remove(id);
            if (p != null && (((AttachmentTarget) p).hasAttached(HOME) || TutorialWorld.isTutorial(p.level())))
                leave(p);
        }
        int tick = server.getTickCount();
        boolean match = (!waiting.isEmpty() || tick % 5 == 0) && GameActivity.inGame();
        if (!waiting.isEmpty()) {
            try {
                ServerLevel target = match ? null : TutorialWorld.prepare(server);
                if (target != null && floor == null) floor = PracticeDeck.build(target);
                for (UUID id : Set.copyOf(waiting.keySet())) {
                    ServerPlayer p = server.getPlayerList().getPlayer(id);
                    if (p == null || match || tick - waiting.get(id) > 1200) {
                        waiting.remove(id);
                        if (p != null) say(p, match ? "对局即将开始，已取消练习。" : "练习场准备超时，请稍后重试。");
                    } else if (target != null) {
                        waiting.remove(id);
                        enter(p, target);
                    }
                }
            } catch (RuntimeException ex) {
                GameplayMod.LOGGER.error("[tutorial] Failed to open practice deck", ex);
                for (UUID id : waiting.keySet()) {
                    var p = server.getPlayerList().getPlayer(id);
                    if (p != null) say(p, "练习场暂不可用。仍可用 /guide 查看图解。");
                }
                waiting.clear();
            } finally {
                if (waiting.isEmpty()) TutorialWorld.release(server);
            }
        }
        for (UUID id : Set.copyOf(active.keySet())) {
            var p = server.getPlayerList().getPlayer(id);
            if (p == null || !TutorialWorld.isTutorial(p.level())) {
                active.remove(id);
                if (p != null) {
                    ((AttachmentTarget) p).removeAttached(HOME);
                    send(p, false);
                }
                continue;
            }
            if (match) {
                leave(p);
                continue;
            }
            if (Math.abs(p.getX()) > 11 || Math.abs(p.getZ()) > 11 || p.getY() < floor - 1 || p.getY() > floor + 6)
                orient(p, 0.5, 9.5, 180);
            Practice state = active.get(id);
            int previous = state.seconds();
            if (state.tick()) {
                orient(p, 4.5, 3.5, 180);
                say(p, "模拟交接完成。你现在是下一棒，继续第 4 格。正式局交棒后会换到另一个随机维度。");
            }
            if (previous != state.seconds() || tick % 40 == 0)
                if (!send(p, false)) p.sendOverlayMessage(Component.literal(state.hint()));
        }
    }

    private static void enter(ServerPlayer p, ServerLevel level) {
        if (!p.isAlive() || p.isPassenger() || p.isSpectator() || p.isSleeping() || p.isFallFlying()
                || TutorialWorld.isTutorial(p.level())) {
            say(p, "当前状态不适合传送，请稍后再试。");
            return;
        }
        var home = new Home(p.level().dimension(), p.position(), p.getYRot(), p.getXRot());
        if (!p.teleportTo(level, 0.5, floor, 9.5, Set.of(), 180, 2, false)) {
            say(p, "传送失败，请稍后重试。");
            return;
        }
        ((AttachmentTarget) p).setAttached(HOME, home);
        active.put(p.getUUID(), new Practice());
        send(p, false);
        say(p, "浮岛练习场 · 从左往右依次右键 5 个材料台。物品与计时仅供演练，不计入正式对局。");
        say(p, "/tutorial hint 看提示   /tutorial restart 重练   /tutorial leave 返回");
        hint(p);
    }

    private static int leave(ServerPlayer p) {
        var server = p.level().getServer();
        UUID id = p.getUUID();
        if (waiting.remove(id) != null) {
            if (waiting.isEmpty()) TutorialWorld.release(server);
            say(p, "已取消练习。");
            return 1;
        }
        AttachmentTarget data = (AttachmentTarget) p;
        Home home = data.getAttached(HOME);
        if (home == null && !TutorialWorld.isTutorial(p.level())) return say(p, "你不在练习场。");
        ServerLevel target = home == null ? null : server.getLevel(home.level());
        if (target == null || TutorialWorld.isTutorial(target)) {
            target = server.overworld();
            var respawn = target.getRespawnData();
            home = new Home(Level.OVERWORLD, Vec3.atBottomCenterOf(respawn.pos()), respawn.yaw(), respawn.pitch());
        }
        Vec3 pos = home.pos();
        if (!p.teleportTo(target, pos.x, pos.y, pos.z, Set.of(), home.yaw(), home.pitch(), false))
            return say(p, "暂时无法返回，请重试 /tutorial leave。");
        active.remove(id);
        data.removeAttached(HOME);
        send(p, false);
        say(p, "已离开练习场。输入 /guide 可重读图解。");
        return 1;
    }

    private static void orient(ServerPlayer p, double x, double z, float yaw) {
        p.teleportTo(p.level(), x, floor, z, Set.of(), yaw, 3, false);
    }

    private static void touch(ServerPlayer p, BlockPos pos) {
        Practice state = active.get(p.getUUID());
        if (state == null || floor == null) return;
        int index = Practice.station(pos.getX(), pos.getZ());
        if (pos.getY() != floor + 1 || !state.tap(index)) {
            p.sendOverlayMessage(Component.literal(state.hint()));
            return;
        }
        boolean done = state.stage() == Practice.GOALS.size();
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                net.minecraft.core.Holder.direct(done ? SoundEvents.PLAYER_LEVELUP : SoundEvents.EXPERIENCE_ORB_PICKUP),
                SoundSource.PLAYERS, p.getX(), p.getY(), p.getZ(), 0.6F, 0.9F + state.stage() * 0.12F, 0L));
        send(p, false);
        say(p, "§a✓ " + Practice.GOALS.get(index) + "§r  " + state.hint());
    }

    private static boolean send(ServerPlayer p, boolean open) {
        if (!ServerPlayNetworking.canSend(p, GuidePacket.TYPE)) return false;
        Practice state = active.get(p.getUUID());
        int stage = state != null ? state.stage() : waiting.containsKey(p.getUUID()) ? GuidePacket.WAITING
                : open && GameActivity.inGame() ? GuidePacket.BUSY : GuidePacket.OUTSIDE;
        ServerPlayNetworking.send(p, new GuidePacket(stage, state == null ? 0 : state.seconds(), open));
        return true;
    }

    private static int say(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal("§b[新手指南] §r" + text));
        return 0;
    }
}
