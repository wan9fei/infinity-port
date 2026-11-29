package net.jhjack.infinity.server;

/**
 * The pure decision behind the TNT chain switch: may an explosion that destroyed a TNT block create
 * a primed TNT?
 *
 * <h2>The two inputs</h2>
 *
 * <ul>
 *   <li>{@code tntChainEnabled} - the M42 switch {@link ExplosionTuning#tntChain()}
 *       ({@code explosion.tntChain}, default {@code false});</li>
 *   <li>{@code tntExplodes} - the vanilla {@code tntExplodes} gamerule
 *       ({@code GameRules.TNT_EXPLODES}, default {@code true}). 26.3 gates the chain inside
 *       {@code TntBlock#wasExploded} ({@code TntBlock.java:72}) <i>and</i> the fuse explosion inside
 *       {@code PrimedTnt#explode} ({@code PrimedTnt.java:129}); mirroring it here keeps the mixin
 *       decision identical to the vanilla predicate instead of "cancel only when the switch is off"
 *       (which would be equivalent today but would hide the gamerule from the unit test).</li>
 * </ul>
 *
 * <h2>Why the explosion's source entity is deliberately not an input</h2>
 *
 * <p>The user asked to disable the TNT <i>chain</i>, not only one hop of it: an explosion can prime
 * TNT whether it came from another {@code PrimedTnt}, a creeper, a bed or a command block, and every
 * primed TNT starts a new explosion. Restricting the disable to "only TNT explosions" (i.e.
 * {@code explosion.getDirectSourceEntity() instanceof PrimedTnt}) would leave the equally fatal
 * creeper -> TNT -> TNT cascade alive and would let a TNT layer still detonate when something else
 * ignites its first block. It also cannot be expressed as one monotone predicate without passing the
 * source, and the source check buys nothing for the reported incident. The source distinction is
 * therefore intentionally absent; a future "only vanilla TNT chains are allowed" option would be a
 * second predicate, not an extra detail of this one.
 *
 * <h2>Truth table</h2>
 *
 * <pre>
 * tntChainEnabled | tntExplodes | allowPriming
 * false           | true        | false        (default: no chain)
 * false           | false       | false        (no chain)
 * true            | true        | true         (26.3 vanilla)
 * true            | false       | false        (vanilla already refuses)
 * </pre>
 *
 * <p>Pure: no Minecraft types, no config read, no allocation - this is what the mixin calls and what
 * {@code ExplosionChainRulesTest} pins.
 */
public final class ExplosionChainRules {

    private ExplosionChainRules() {}

    /**
     * Whether an explosion-destroyed TNT block may be replaced by a primed TNT.
     *
     * @param tntChainEnabled the {@code explosion.tntChain} switch
     * @param tntExplodes     the vanilla {@code tntExplodes} gamerule
     * @return {@code tntChainEnabled && tntExplodes}; {@code false} for the default configuration
     */
    public static boolean allowPriming(boolean tntChainEnabled, boolean tntExplodes) {
        return tntChainEnabled && tntExplodes;
    }
}
