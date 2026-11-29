package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.DeepLavaSeas;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M42-B: replaces the global fluid picker of a random dimension that registered itself with
 * {@link DeepLavaSeas}.
 *
 * <h2>Why a mixin</h2>
 *
 * <p>{@code NoiseBasedChunkGenerator} is {@code final} and builds the picker in the private static
 * {@code createFluidPicker(NoiseGeneratorSettings)} (reference source
 * {@code world/level/levelgen/NoiseBasedChunkGenerator.java:79-91}), memoised once per generator in
 * the constructor (line 76: {@code Suppliers.memoize(() -> createFluidPicker(settings.value()))}).
 * There is no public hook, no subclass and no field the port could reach, so the only place a
 * replacement can be installed without touching vanilla sources is the return of that private
 * method.
 *
 * <p>The injection is a plain {@code @Inject(at = RETURN)}; the replacement itself is the pure
 * decision of {@link DeepLavaSeas#wrap}:
 * <ul>
 *   <li>unregistered settings (every vanilla {@code NoiseGeneratorSettings} preset, i.e. the
 *       overworld, the nether, the end, the floating islands preset used by G dimensions and the
 *       relay levels) -&gt; the vanilla picker is returned unchanged;</li>
 *   <li>registered settings with a lava default fluid -&gt; unchanged (a lava sea stays lava);</li>
 *   <li>registered settings with any other default fluid -&gt; a picker that returns the settings'
 *       own sea status at every position, i.e. the default fluid fills to the world bottom and the
 *       hard-coded lava layer below {@code y=-54} is gone.</li>
 * </ul>
 *
 * <p>This runs <b>once per generator</b> (the memoized picker is created on the first chunk
 * generation of that dimension), never per block; the injected lambda itself is one boolean read plus
 * one field read per block. See {@code docs/research/115-m42b-fluid-seam.md} for the crash chain and
 * the acceptance runbook.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseFluidPickerMixin {

    @Inject(method = "createFluidPicker", at = @At("RETURN"), cancellable = true, require = 1)
    private static void infinity$noDeepLavaSea(NoiseGeneratorSettings settings,
                                               CallbackInfoReturnable<Aquifer.FluidPicker> cir) {
        Aquifer.FluidPicker vanilla = cir.getReturnValue();
        Aquifer.FluidPicker wrapped = DeepLavaSeas.wrap(settings, vanilla);
        if (wrapped != vanilla) {
            InfinityMod.LOGGER.info(
                    "[fluid] deepLavaSea=false: global fluid picker of this dimension follows "
                            + "defaultFluid={} down to the world bottom (seaLevel={}, minY={}); "
                            + "no hard-coded y={} lava sea",
                    BuiltInRegistries.BLOCK.getKey(settings.defaultFluid().getBlock()),
                    settings.seaLevel(), settings.noiseSettings().minY(),
                    DeepLavaSeas.VANILLA_LAVA_LEVEL);
        }
        cir.setReturnValue(wrapped);
    }
}
