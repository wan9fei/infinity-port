package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Turns {@code MinecraftServer#getLevel} into a lazy factory for {@code infinity:dim_<id>}.
 *
 * <h2>Why this exists</h2>
 *
 * <p>26.3 resolves a returning player's dimension in {@code PrepareSpawnTask#start}:
 *
 * <pre>
 * ServerLevel spawnLevel = loadedPosition.dimension().map(this.server::getLevel)
 *         .orElseGet(() -&gt; ... overworld ...);
 * </pre>
 *
 * <p>{@code Optional#map} turns a {@code null} answer into an empty {@code Optional}, so a dimension
 * whose {@code ServerLevel} was not built yet <b>silently</b> sends the player to the overworld
 * (verified on a real client before this hook existed). Nothing about that call site can be
 * intercepted with a Fabric event, hence the mixin.
 *
 * <h2>Why synchronously</h2>
 *
 * <p>The login path runs in the configuration phase, from {@code MinecraftServer#tickConnection}
 * (which is outside {@code tickChildren}'s {@code for (ServerLevel : getAllLevels())} loop) or from
 * the scheduled-packet queue (which runs before {@code tickServer}). Inserting into
 * {@code MinecraftServer.levels} there cannot invalidate a live iterator, so the level is published
 * immediately; {@code DimensionManager#getOrCreate} keeps the deferred/pending behaviour for the
 * command path, where the call can happen mid-tick.
 *
 * <h2>Hot path</h2>
 *
 * <p>{@code getLevel} is called every tick by several vanilla systems, so the handler returns on the
 * first line for the normal case ({@code getReturnValue() != null}) and only pays a namespace check
 * when the lookup failed.
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {

    @Inject(method = "getLevel", at = @At("RETURN"), cancellable = true)
    private void infinity$lazyLevel(ResourceKey<Level> key, CallbackInfoReturnable<ServerLevel> cir) {
        if (cir.getReturnValue() != null) {
            return;
        }
        if (key == null || !InfinityMod.MOD_ID.equals(key.identifier().getNamespace())) {
            return;
        }
        ServerLevel level;
        try {
            // Parses dim_<id>, builds the level, publishes it in MinecraftServer.levels.
            level = DimensionManager.getOrCreateNowFromKey((MinecraftServer) (Object) this, key);
        } catch (Throwable t) {
            // Never let a broken dimension escape into vanilla's getLevel: the caller (login, respawn,
            // /execute in, teleports) would turn that into a kick or a server crash. Returning null
            // keeps 26.3's own fallback behaviour.
            InfinityMod.LOGGER.error("[lazy] getLevel({}) failed: {}", key.identifier(), t.toString(), t);
            return;
        }
        if (level != null) {
            cir.setReturnValue(level);
        }
    }
}
