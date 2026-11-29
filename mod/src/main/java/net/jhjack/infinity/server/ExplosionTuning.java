package net.jhjack.infinity.server;

import net.jhjack.infinity.config.TuningSupport;

/**
 * The M42 tuning keys of the explosion work: whether an explosion may still prime (chain into) a
 * TNT block.
 *
 * <h2>The vanilla behaviour this switches (26.3 reference source)</h2>
 *
 * <p>{@code world/level/block/TntBlock.java:71-76}:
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
 * <p>is the <b>only</b> vanilla path that turns an explosion-destroyed TNT block into a new primed
 * entity ({@code BlockBehaviour.java:187-188} calls {@code block.wasExploded} after the block is
 * replaced with air). {@code PrimedTnt.getRandomShortFuse(80, random)} returns
 * {@code 10..29} ticks ({@code PrimedTnt.java:185-186}), so one TNT explosion primes every TNT block
 * in its radius with a 0.5-1.45 s fuse: that is the chain reaction.
 *
 * <h2>Keys</h2>
 *
 * <ul>
 *   <li>{@code explosion.tntChain=false} (default): an explosion never primes a TNT block. A TNT
 *       block caught in a blast is simply destroyed. Every non-explosion ignition path is untouched:
 *       {@code TntBlock#prime} from redstone ({@code onPlace}/{@code neighborChanged},
 *       {@code TntBlock.java:43-59}), flint-and-steel / fire charge ({@code useItemOn},
 *       {@code TntBlock.java:99-128}), a burning arrow ({@code onProjectileHit},
 *       {@code TntBlock.java:131-147}), breaking an {@code unstable} TNT
 *       ({@code playerWillDestroy}, {@code TntBlock.java:61-68}) and {@code /summon tnt}.</li>
 *   <li>{@code explosion.tntChain=true}: the 26.3 behaviour byte for byte (a new {@link
 *       net.minecraft.world.entity.item.PrimedTnt} per destroyed TNT block, still gated by the
 *       {@code tntExplodes} gamerule).</li>
 * </ul>
 *
 * <h2>Why this exists</h2>
 *
 * <p>{@code docs/recon/87-playtest-evidence.md} section 7.4: the second playtest ended in a vanilla
 * watchdog shutdown ({@code A single server tick took 120.00 seconds}) with the stack top in
 * {@code PrimedTnt.tick} -> {@code EntitySectionStorage.getEntities}. A random dimension whose whole
 * ground was TNT ({@code ground=tnt}) chained the entire layer the moment one block was lit; the
 * per-tick section-collision scan of thousands of {@code PrimedTnt} took the server down. The
 * guard counts only {@code ItemEntity}/{@code FallingBlockEntity} (section 5.4), so it cannot see
 * this entity class at all. Disabling the chain removes the cause instead of guarding the symptom.
 *
 * <h2>Memoisation (docs/research/84 section 5)</h2>
 *
 * <p>{@code wasExploded} runs for every TNT block a blast destroys, so the getter must stay a
 * {@link TuningSupport} cache lookup: the config file is read once per JVM, never per block.
 */
public final class ExplosionTuning {

    /** Whether an explosion may prime a TNT block; {@code false} = no TNT chain (default). */
    public static final String TNT_CHAIN_KEY = "explosion.tntChain";

    /** Documented default of {@link #tntChain()}: {@code false}, i.e. the user's "no chain" rule. */
    public static final boolean DEFAULT_TNT_CHAIN = false;

    static {
        TuningSupport.define(TNT_CHAIN_KEY, "false",
                "false (default) = an explosion never primes a TNT block, so a TNT layer cannot "
                        + "chain-explode (the 2026-11-24 TNT-ground watchdog crash). true = 26.3 "
                        + "vanilla behaviour (TntBlock#wasExploded spawns a short-fuse PrimedTnt per "
                        + "destroyed TNT block; still gated by the tntExplodes gamerule). Redstone, "
                        + "flint-and-steel, fire charge, burning arrows, unstable-block breaks and "
                        + "/summon tnt are never affected");
    }

    private ExplosionTuning() {}

    /** Forces the registered keys into {@code config/infinity.properties} (startup, cold path). */
    public static void materialise() {
        TuningSupport.materialise();
    }

    /**
     * Whether explosion-destroyed TNT may become a primed TNT.
     *
     * @return {@code false} by default: the chain reaction is disabled
     */
    public static boolean tntChain() {
        return TuningSupport.flag(TNT_CHAIN_KEY, DEFAULT_TNT_CHAIN);
    }

    /**
     * Alias of {@link #tntChain()} with the wording of the rule rather than of the key: "is the
     * explosion -> TNT ignition chain enabled?".
     */
    public static boolean chainEnabled() {
        return tntChain();
    }

    /** One line for the startup/diagnostics log. */
    public static String describe() {
        return TNT_CHAIN_KEY + "=" + tntChain() + " (false = no explosion-primed TNT; 26.3 vanilla = "
                + "true)";
    }
}
