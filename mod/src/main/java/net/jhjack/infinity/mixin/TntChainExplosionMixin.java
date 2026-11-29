package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.ExplosionChainRules;
import net.jhjack.infinity.server.ExplosionTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Disables the TNT chain reaction: an explosion no longer primes the TNT blocks it destroys (M42).
 *
 * <h2>Vanilla path being cancelled</h2>
 *
 * <p>{@code world/level/block/TntBlock.java:71-76} (26.3):
 *
 * <pre>
 * {@literal @Override}
 * public void wasExploded(final ServerLevel level, final BlockPos pos, final Explosion explosion) {
 *    if (level.getGameRules().get(GameRules.TNT_EXPLODES)) {
 *       PrimedTnt primed = new PrimedTnt(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
 *             explosion.getIndirectSourceEntity());
 *       primed.setFuse(PrimedTnt.getRandomShortFuse(primed.getFuse(), level.getRandom()));
 *       level.addFreshEntity(primed);
 *    }
 * }
 * </pre>
 *
 * <p>{@code BlockBehaviour.java:187-188} is the only caller: after the explosion replaced the block
 * with air it calls {@code block.wasExploded(level, pos, explosion)}. Cancelling at {@code HEAD} keeps
 * the block destroyed and simply creates no entity; there is nothing to undo.
 *
 * <h2>What is deliberately <i>not</i> touched</h2>
 *
 * <p>This is the only vanilla "explosion primes TNT" path. All other ignition paths go through
 * {@code TntBlock#prime} and stay exactly as 26.3 ships them:
 * {@code onPlace}/{@code neighborChanged} (redstone, {@code TntBlock.java:43-59}), {@code useItemOn}
 * (flint and steel / fire charge, {@code TntBlock.java:99-128}), {@code onProjectileHit} (a burning
 * arrow, {@code TntBlock.java:131-147}), {@code playerWillDestroy} of an {@code unstable=true} block
 * ({@code TntBlock.java:61-68}) and {@code /summon tnt}. {@code explosion.tntChain=true} restores
 * the vanilla body byte for byte.
 *
 * <h2>Registration</h2>
 *
 * <p>The class must be listed in {@code infinity.mixins.json} ({@code mixins} array) as
 * {@code TntChainExplosionMixin}; that shared file is owned by the lead, so this task does not edit
 * it (the registration snippet is handed over instead).
 */
@Mixin(TntBlock.class)
public abstract class TntChainExplosionMixin {

    @Inject(method = "wasExploded", at = @At("HEAD"), cancellable = true)
    private void infinity$disableTntChain(ServerLevel level, BlockPos pos, Explosion explosion,
                                          CallbackInfo info) {
        // The vanilla body reads the same gamerule (TntBlock.java:72); passing it in keeps the
        // pure rule's truth table identical to vanilla's predicate.
        boolean tntExplodes = level.getGameRules().get(GameRules.TNT_EXPLODES);
        if (!ExplosionChainRules.allowPriming(ExplosionTuning.tntChain(), tntExplodes)) {
            info.cancel();
        }
    }
}
