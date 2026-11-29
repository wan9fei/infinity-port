package net.jhjack.infinity.mixin.sodium;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

/**
 * Gate for {@code infinity.sodium.mixins.json}: keeps the Sodium tint bridge an <b>optional</b>
 * integration.
 *
 * <p>{@code fabric.mod.json} only {@code depends} on Fabric Loader, Fabric API and Minecraft, never
 * on Sodium, so the same jar must start (and lose nothing) on a vanilla/Indigo client. Mixin cannot
 * express that in JSON, and {@code required: false} alone is not enough: it tolerates a missing
 * <em>config</em>, but a mixin whose target class is absent would still be an apply error. The
 * plugin is the supported way to decide per mixin class, and it is the reason
 * {@code SodiumBlockRendererMixin} may reference Sodium types directly - the class is only loaded
 * when {@link #shouldApplyMixin} returns {@code true}.
 *
 * <p>It applies only when <b>both</b> hold:
 *
 * <ol>
 *   <li>the environment is {@link EnvType#CLIENT} - Sodium is a client mod, and the bridge touches
 *       {@code net.minecraft.client.*};</li>
 *   <li>Sodium's mod id {@code sodium} is loaded. The artifact is {@code sodium-fabric}, but its
 *       {@code fabric.mod.json} id is just {@code sodium} (checked on
 *       {@code sodium-fabric-0.9.3-beta.4+mc26.3.jar}), so that is the id tested.</li>
 * </ol>
 *
 * <p>The target class name is checked too: if a future config edit or a Sodium relocation changed
 * it, skipping is safer than attempting an apply against an unknown class. The detected Sodium
 * version is logged once, and a warning is printed when it is outside the {@code 0.9.x} series this
 * bridge was written against, so a "no tint under Sodium" report can be diagnosed from
 * {@code latest.log} instead of guesswork. Note the log line uses its own SLF4J logger named
 * {@code infinity} (the same name as {@code InfinityMod.LOGGER}) rather than loading the mod's
 * entrypoint class: a mixin plugin runs during mixin-config preparation, earlier than mod
 * initialisation, and must not force-load game-touching mod classes that early.
 *
 * <p>{@code shouldApplyMixin} must never throw: a plugin exception aborts the whole config. Every
 * loader access is therefore wrapped, with {@code false} (do nothing) as the fallback, because the
 * vanilla {@code ModelBlockRendererMixin} and {@code IndigoAltModelBlockRendererMixin} still cover
 * the non-Sodium paths.
 */
public final class InfinitySodiumMixinPlugin implements IMixinConfigPlugin {

    /** Sodium's {@code fabric.mod.json} id (the artifact is {@code sodium-fabric}, the id is not). */
    private static final String SODIUM_MOD_ID = "sodium";

    /** The Sodium build this bridge was written and compiled against. */
    private static final String BRIDGED_VERSION = "0.9.3-beta.4+mc26.3";

    /** Versions starting with this are the series the bridge was verified against. */
    private static final String BRIDGED_SERIES = "0.9.";

    /** The only class this config mixes into; see {@link SodiumBlockRendererMixin}. */
    private static final String TARGET_CLASS =
            "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer";

    /** The mod logger's name; duplicated as a literal to avoid loading {@code InfinityMod} early. */
    private static final Logger LOGGER = LoggerFactory.getLogger("infinity");

    /** One-shot guard for the version line ({@code shouldApplyMixin} runs per mixin class). */
    private static boolean announced;

    @Override
    public void onLoad(String mixinPackage) {
        // Nothing to do: the decision needs only Fabric Loader, which is already running.
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        try {
            FabricLoader loader = FabricLoader.getInstance();
            if (loader.getEnvironmentType() != EnvType.CLIENT) {
                return false;
            }
            if (!loader.isModLoaded(SODIUM_MOD_ID)) {
                return false;
            }
            if (!TARGET_CLASS.equals(targetClassName)) {
                warnSafe("Sodium block-tint bridge declared for unexpected target {}; skipping {}",
                        targetClassName, mixinClassName);
                return false;
            }
            announceVersion(loader);
            return true;
        } catch (Throwable t) {
            // Loader not ready (or a non-Fabric environment): skipping is always safe.
            warnSafe("Sodium block-tint bridge could not query Fabric Loader ({}); skipping", t);
            return false;
        }
    }

    /** Logs once whether the detected Sodium version is inside the verified series. */
    private static void announceVersion(FabricLoader loader) {
        if (announced) {
            return;
        }
        announced = true;
        String version = loader.getModContainer(SODIUM_MOD_ID)
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElse("unknown");
        if (version.startsWith(BRIDGED_SERIES)) {
            LOGGER.info(
                    "[client] Sodium {} detected: the per-dimension block tint bridge is active "
                            + "(infinity.sodium.mixins.json, compiled against {})",
                    version, BRIDGED_VERSION);
        } else {
            LOGGER.warn(
                    "[client] Sodium {} detected, but the block tint bridge was written for {}: "
                            + "the tint hook is best-effort and is skipped silently if Sodium's "
                            + "BlockRenderer methods changed",
                    version, BRIDGED_VERSION);
        }
    }

    /** Best-effort warning that must itself never throw during mixin preparation. */
    private static void warnSafe(String message, Object... args) {
        try {
            LOGGER.warn(message, args);
        } catch (Throwable ignored) {
            // Logging is evidence, not correctness.
        }
    }
}

