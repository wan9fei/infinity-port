package net.jhjack.gameplay.recipe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps Roughly Enough Items (REI) synchronized with newly generated dynamic recipes (#9).
 *
 * <p><b>Why REI showed the previous round's recipes</b>:
 * <ol>
 *   <li>On a dedicated server, REI's {@code PackType.SERVER_DATA} reload listener invokes
 *       {@code ReloadManagerImpl.reloadPlugins} while {@code ReloadableServerResources} is still
 *       finishing and <b>before</b> {@code MinecraftServer#reloadResources} swaps
 *       {@code server.resources} to the new {@code RecipeManager}. As a result,
 *       {@code ServerDisplayRegistryImpl#fillRecipes()} reads the <em>previous</em> round's recipes;</li>
 *   <li>In addition, {@code ServerDisplaysHolder} waits 10 ticks of {@code everySecond()} (10 s)
 *       before cutting a new {@code displaysByVersion} and sending {@code DisplaySyncPacket(SET)}.</li>
 * </ol>
 *
 * <p>Calling {@link #onDatapackReloaded(MinecraftServer)} inside {@link DynamicRecipeDatapack}'s
 * {@code whenComplete} runs <em>after</em> {@code server.resources} has updated to the new recipes.
 * Via reflection (no compile-time REI dependency), it reloads REI server plugins against the new
 * {@code RecipeManager}, flushes {@code ServerDisplaysHolder}, and immediately pushes
 * {@code DisplaySyncPacket(SET)} to all connected clients.
 */
public final class ReiDynamicRecipeSync {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");
    private static final String REI_MOD_ID = "roughlyenoughitems";

    private ReiDynamicRecipeSync() {}

    public static void onDatapackReloaded(MinecraftServer server) {
        if (server == null || !isReiLoaded()) {
            return;
        }
        try {
            if (server.isDedicatedServer()) {
                syncDedicatedServer(server);
            } else {
                syncClientSingleplayer(server);
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] REI 动态配方同步失败（不影响原版配方书与合成）: {}", t.toString());
        }
    }

    static boolean isReiLoaded() {
        try {
            return FabricLoader.getInstance().isModLoaded(REI_MOD_ID);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void syncDedicatedServer(MinecraftServer server) throws Exception {
        Class<?> reloadMgrCls = Class.forName("me.shedaniel.rei.impl.common.plugins.ReloadManagerImpl");
        Class<?> reloadStageCls = Class.forName("me.shedaniel.rei.api.common.registry.ReloadStage");
        Class<?> interruptCls = Class.forName("me.shedaniel.rei.impl.common.plugins.ReloadInterruptionContext");

        Object neverInterrupt = interruptCls.getMethod("ofNever").invoke(null);
        Method reloadPlugins = reloadMgrCls.getMethod("reloadPlugins", reloadStageCls, interruptCls);
        reloadPlugins.invoke(null, null, neverInterrupt);

        Class<?> serverRegApiCls = Class.forName("me.shedaniel.rei.api.common.registry.display.ServerDisplayRegistry");
        Object serverRegistry = serverRegApiCls.getMethod("getInstance").invoke(null);
        if (serverRegistry != null) {
            flushServerDisplayRegistry(server, serverRegistry);
        }
        LOG.info("[gameplay] 已触发 REI 服务端重载并立即向客户端同步最新动态配方");
    }

    private static void flushServerDisplayRegistry(MinecraftServer server, Object serverRegistry)
            throws Exception {
        Class<?> implCls = serverRegistry.getClass();
        Object holder = implCls.getMethod("holder").invoke(serverRegistry);
        if (holder != null) {
            Method everySecond = holder.getClass().getDeclaredMethod("everySecond");
            everySecond.setAccessible(true);
            Field timerField = holder.getClass().getDeclaredField("timeUntilCollection");
            timerField.setAccessible(true);
            int remaining = timerField.getInt(holder);
            if (remaining > 0) {
                timerField.setInt(holder, 1);
                everySecond.invoke(holder);
            }
        }

        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }
        List<ServerPlayer> eligible = filterReceivablePlayers(players);
        if (eligible.isEmpty()) {
            return;
        }
        Method updatePlayers = implCls.getDeclaredMethod("updatePlayers", RegistryAccess.class, List.class);
        updatePlayers.setAccessible(true);
        updatePlayers.invoke(serverRegistry, server.registryAccess(), eligible);
    }

    private static List<ServerPlayer> filterReceivablePlayers(List<ServerPlayer> players) {
        try {
            Class<?> syncPacketCls = Class.forName("me.shedaniel.rei.impl.common.networking.DisplaySyncPacket");
            Object packetType = syncPacketCls.getField("TYPE").get(null);
            Class<?> payloadTypeCls = Class.forName(
                    "net.minecraft.network.protocol.common.custom.CustomPacketPayload$Type");
            Class<?> netMgrCls = Class.forName("dev.architectury.networking.NetworkManager");
            Method canReceive = netMgrCls.getMethod("canPlayerReceive", ServerPlayer.class, payloadTypeCls);
            List<ServerPlayer> eligible = new java.util.ArrayList<>(players.size());
            for (ServerPlayer player : players) {
                if (player != null && Boolean.TRUE.equals(canReceive.invoke(null, player, packetType))) {
                    eligible.add(player);
                }
            }
            return eligible;
        } catch (Throwable t) {
            return players;
        }
    }

    private static void syncClientSingleplayer(MinecraftServer server) {
        try {
            Class<?> clientCoreCls = Class.forName("me.shedaniel.rei.RoughlyEnoughItemsCoreClient");
            Class<?> mutableLongCls = Class.forName("org.apache.commons.lang3.mutable.MutableLong");
            Class<?> reloadStageCls = Class.forName("me.shedaniel.rei.api.common.registry.ReloadStage");
            Method reloadPlugins = clientCoreCls.getMethod("reloadPlugins", mutableLongCls, reloadStageCls);
            Class<?> mcCls = Class.forName("net.minecraft.client.Minecraft");
            Object mc = mcCls.getMethod("getInstance").invoke(null);
            if (mc != null) {
                mcCls.getMethod("execute", Runnable.class).invoke(mc, (Runnable) () -> {
                    try {
                        reloadPlugins.invoke(null, null, null);
                    } catch (Throwable t) {
                        LOG.debug("[gameplay] 单人 REI 客户端重载失败: {}", t.toString());
                    }
                });
            }
        } catch (Throwable t) {
            LOG.debug("[gameplay] 跳过单人 REI 同步: {}", t.toString());
        }
    }
}
