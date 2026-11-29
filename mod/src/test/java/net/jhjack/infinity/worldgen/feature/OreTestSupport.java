package net.jhjack.infinity.worldgen.feature;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/**
 * One-shot vanilla registry bootstrap for the pure-JVM ore tests.
 *
 * <p>{@link OrePool}, {@link VanillaShapeOreFeature} and the legacy {@link OrePalette} all reference
 * real {@code Blocks} constants / the block registry, so their tests need
 * {@link Bootstrap#bootStrap()} exactly once per JVM (the same pattern
 * {@code RandomDimensionContentTest}/{@code SkyAttributeTest} use). Keeping it in one place means a
 * new test class cannot forget it and a second bootstrap call cannot happen.
 */
final class OreTestSupport {

    private static boolean bootstrapped;

    private OreTestSupport() {}

    /** Bootstraps the vanilla registries once; safe to call from every test class. */
    static synchronized void bootstrap() {
        if (bootstrapped) {
            return;
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        bootstrapped = true;
    }
}
