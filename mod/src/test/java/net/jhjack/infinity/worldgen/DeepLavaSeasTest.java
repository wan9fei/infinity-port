package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.MapCodec;
import java.util.List;
import java.util.Optional;
import net.jhjack.infinity.worldgen.random.RandomWorldPlan;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.world.item.DyeColor;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * M42-B unit tests of {@link DeepLavaSeas}: the pure decision that replaces
 * {@code NoiseBasedChunkGenerator#createFluidPicker}.
 *
 * <p>The tests reproduce the 26.3 picker (reference source
 * {@code world/level/levelgen/NoiseBasedChunkGenerator.java:79-91}) in {@link #vanillaPicker} so the
 * "lava dimension is unchanged" cases are checked point for point instead of by prose. They need no
 * server: the vanilla {@link Bootstrap} is enough for {@code Blocks}/block states, exactly like
 * {@code LushWorldPlanTest}.
 *
 * <p>Coverage (task-34 acceptance items):
 * <ol>
 *   <li>registration is by object identity - a registered settings object is wrapped, an equal but
 *       unregistered one (the vanilla-preset case) is not;</li>
 *   <li>a water default fluid never produces lava at any y (including -64, -54, -55, seaLevel-1,
 *       seaLevel, seaLevel+1): the default fluid fills to the world bottom (20w14 semantics);</li>
 *   <li>a lava default fluid keeps the 26.3 picker exactly, point for point (including y &lt; -54);</li>
 *   <li>packed void ({@code seaLevel=minY}, {@code defaultFluid=AIR}), solid-liquid dimensions and
 *       the noodle bottom sea ({@code seaLevel=-55}) behave as designed;</li>
 *   <li>vanilla OVERWORLD/NETHER-style settings are never wrapped and keep their deep lava sea;</li>
 *   <li>the {@code worldgen.deepLavaSea} debug switch restores the 26.3 behaviour.</li>
 * </ol>
 */
class DeepLavaSeasTest {

    private static boolean bootstrapped;

    /** A material rule placeholder: the picker decision never touches the surface rule. */
    private static final MaterialRule NO_MATERIAL_RULE = new MaterialRule() {
        @Override
        public RuleEvaluator compile(MaterialRuleContext context) {
            throw new UnsupportedOperationException("test dummy");
        }

        @Override
        public MapCodec<? extends MaterialRule> codec() {
            throw new UnsupportedOperationException("test dummy");
        }
    };

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /** The 26.3 {@code createFluidPicker} expression, verbatim (lava level -54). */
    private static Aquifer.FluidPicker vanillaPicker(int seaLevel, BlockState defaultFluid) {
        Aquifer.FluidStatus lavaStatus = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
        Aquifer.FluidStatus seaStatus = new Aquifer.FluidStatus(seaLevel, defaultFluid);
        Aquifer.FluidStatus emptyStatus = new Aquifer.FluidStatus(
                DimensionType.MIN_Y * 2, Blocks.AIR.defaultBlockState());
        return (x, y, z) -> SharedConstants.DEBUG_DISABLE_FLUID_GENERATION
                ? emptyStatus
                : y < Math.min(-54, seaLevel) ? lavaStatus : seaStatus;
    }

    /** A random-dimension-shaped {@link NoiseGeneratorSettings}; one object per {@code register}. */
    private static NoiseGeneratorSettings settings(BlockState defaultFluid, int seaLevel) {
        return new NoiseGeneratorSettings(
                new NoiseSettings(-64, 384),
                Blocks.STONE.defaultBlockState(),
                defaultFluid,
                RandomWorldPlan.voidRouter(),
                Holder.direct(NO_MATERIAL_RULE),
                List.of(),
                seaLevel,
                false,
                Optional.empty(),
                false,
                NoiseGeneratorSettings.DebugFunctions.EMPTY);
    }

    /** Every y of the -64..319 random-dimension box plus the interesting contact rows. */
    private static int[] ys() {
        int[] y = new int[384 + 6];
        int i = 0;
        for (int v = -64; v <= 319; v++) {
            y[i++] = v;
        }
        y[i++] = -80;
        y[i++] = -65;
        y[i++] = -55;
        y[i++] = -54;
        y[i++] = -53;
        y[i++] = 320;
        return y;
    }

    // ---------------------------------------------------------------------------------------
    // (a) registration judgement - identity, not equality
    // ---------------------------------------------------------------------------------------

    @Test
    void registeredSettingsAreWrappedButEqualUnregisteredOnesAreNot() {
        NoiseGeneratorSettings ours = settings(Blocks.WATER.defaultBlockState(), 63);
        // Same record content, different object: the vanilla-preset situation. It must NOT be
        // wrapped even though `equals` holds - the registry is an IdentityHashMap.
        NoiseGeneratorSettings vanillaStyle = new NoiseGeneratorSettings(
                ours.noiseSettings(), ours.defaultBlock(),
                ours.defaultFluid(), ours.noiseRouter(), ours.materialRule(),
                ours.spawnTarget(), ours.seaLevel(), ours.disableMobGeneration(),
                ours.aquifers(), ours.useLegacyRandomSource(), ours.debugFunctions());
        assertFalse(DeepLavaSeas.isRegistered(ours));
        assertFalse(DeepLavaSeas.isRegistered(vanillaStyle));
        assertEquals(ours, vanillaStyle, "the two settings must be equal for the identity test");
        Aquifer.FluidPicker vanilla = vanillaPicker(63, Blocks.WATER.defaultBlockState());
        assertSame(vanilla, DeepLavaSeas.wrap(vanillaStyle, vanilla),
                "an unregistered (vanilla-style) settings must not be wrapped");

        DeepLavaSeas.register(ours);
        assertTrue(DeepLavaSeas.isRegistered(ours));
        assertFalse(DeepLavaSeas.isRegistered(vanillaStyle));
        assertNotSame(vanilla, DeepLavaSeas.wrap(ours, vanilla),
                "a registered settings must be wrapped");
    }

    // ---------------------------------------------------------------------------------------
    // (b) water / air / solid default fluids: never lava, fill to the world bottom
    // ---------------------------------------------------------------------------------------

    @Test
    void registeredNonLavaDefaultFluidNeverProducesLava() {
        // A surface-like sea level, the forced void/flat 0, the last water-above-lava sea level (-53),
        // the exact hard-coded lava level (-54), the noodle bottom sea (-55) and minY (-64).
        for (int seaLevel : new int[] {127, 63, 32, 0, -53, -54, -55, -64}) {
            NoiseGeneratorSettings settings = settings(Blocks.WATER.defaultBlockState(), seaLevel);
            DeepLavaSeas.register(settings);
            Aquifer.FluidPicker wrapped = DeepLavaSeas.wrap(settings, vanillaPicker(seaLevel,
                    Blocks.WATER.defaultBlockState()));
            for (int y : ys()) {
                BlockState state = wrapped.computeFluid(1_000, y, -2_000).at(y);
                assertFalse(state.is(Blocks.LAVA),
                        "water dimension seaLevel=" + seaLevel + " produced lava at y=" + y);
                assertEquals(y < seaLevel, state.is(Blocks.WATER),
                        "water dimension seaLevel=" + seaLevel + " at y=" + y
                                + " must be water iff below the sea level, was " + state);
            }
        }
    }

    @Test
    void theWaterOverLavaPlaneIsGoneAtYMinus54Minus55() {
        // The fourth-playtest crash: lazy void/lush dimensions get built seaLevel=0, so vanilla water
        // filled y=-54..-1 and lava y=-64..-55. The wrapped picker must give water at both rows.
        NoiseGeneratorSettings settings = settings(Blocks.WATER.defaultBlockState(), 0);
        DeepLavaSeas.register(settings);
        Aquifer.FluidPicker wrapped = DeepLavaSeas.wrap(settings,
                vanillaPicker(0, Blocks.WATER.defaultBlockState()));
        assertTrue(wrapped.computeFluid(0, -54, 0).at(-54).is(Blocks.WATER),
                "y=-54 must be water, not the air above a lava layer");
        assertTrue(wrapped.computeFluid(0, -55, 0).at(-55).is(Blocks.WATER),
                "y=-55 must be the default fluid, not lava");
        assertTrue(wrapped.computeFluid(0, -64, 0).at(-64).is(Blocks.WATER));

        // And the contrast with 26.3, which is what made the plane: water above lava.
        assertTrue(vanillaPicker(0, Blocks.WATER.defaultBlockState())
                .computeFluid(0, -54, 0).at(-54).is(Blocks.WATER));
        assertTrue(vanillaPicker(0, Blocks.WATER.defaultBlockState())
                .computeFluid(0, -55, 0).at(-55).is(Blocks.LAVA));
    }

    @Test
    void airAndSolidDefaultFluidsFillToTheWorldBottomInsteadOfLava() {
        // A packed void already forces seaLevel=minY and defaultFluid=AIR; a non-packed void/flat
        // dimension keeps its drawn "solid liquid" as defaultFluid. Neither may get a lava floor.
        NoiseGeneratorSettings air = settings(Blocks.AIR.defaultBlockState(), -64);
        DeepLavaSeas.register(air);
        Aquifer.FluidPicker airPicker = DeepLavaSeas.wrap(air,
                vanillaPicker(-64, Blocks.AIR.defaultBlockState()));
        for (int y : ys()) {
            BlockState state = airPicker.computeFluid(0, y, 0).at(y);
            assertFalse(state.is(Blocks.LAVA), "packed void produced lava at y=" + y);
            assertTrue(state.isAir(), "packed void must be air at y=" + y + ", was " + state);
        }
        // In the world box the replacement is identical to 26.3 for sea level == minY.
        for (int y = -64; y <= 319; y++) {
            assertEquals(vanillaPicker(-64, Blocks.AIR.defaultBlockState())
                    .computeFluid(0, y, 0).at(y), airPicker.computeFluid(0, y, 0).at(y));
        }

        NoiseGeneratorSettings solid = settings(Blocks.CONCRETE.pick(DyeColor.PINK).defaultBlockState(), 32);
        DeepLavaSeas.register(solid);
        Aquifer.FluidPicker solidPicker = DeepLavaSeas.wrap(solid,
                vanillaPicker(32, Blocks.CONCRETE.pick(DyeColor.PINK).defaultBlockState()));
        for (int y = -64; y <= -54; y++) {
            BlockState state = solidPicker.computeFluid(0, y, 0).at(y);
            assertFalse(state.is(Blocks.LAVA), "solid-liquid dimension produced lava at y=" + y);
            assertTrue(state.is(Blocks.CONCRETE.pick(DyeColor.PINK)),
                    "solid-liquid dimension must be solid at y=" + y + ", was " + state);
        }
        // 26.3 instead put lava at y <= -55 (the branch this class removes).
        assertTrue(vanillaPicker(32, Blocks.CONCRETE.pick(DyeColor.PINK).defaultBlockState())
                .computeFluid(0, -55, 0).at(-55).is(Blocks.LAVA));
    }

    @Test
    void noodleBottomSeaIsThePacksWaterNotLava() {
        // NoodleNoise.settings: defaultFluid=water, seaLevel=-55 (9 bottom layers). 26.3 injected
        // lava for y=-64..-56; the pack's own sea level means water there and air from -55 up.
        NoiseGeneratorSettings noodle = settings(Blocks.WATER.defaultBlockState(), -55);
        DeepLavaSeas.register(noodle);
        Aquifer.FluidPicker wrapped = DeepLavaSeas.wrap(noodle,
                vanillaPicker(-55, Blocks.WATER.defaultBlockState()));
        for (int y = -64; y <= -56; y++) {
            assertTrue(wrapped.computeFluid(0, y, 0).at(y).is(Blocks.WATER),
                    "noodle y=" + y + " must be water");
            assertFalse(wrapped.computeFluid(0, y, 0).at(y).is(Blocks.LAVA),
                    "noodle y=" + y + " must not be lava");
        }
        assertTrue(wrapped.computeFluid(0, -55, 0).at(-55).isAir(),
                "noodle sea surface (y=-55) is air, exactly because seaLevel=-55");
        assertTrue(vanillaPicker(-55, Blocks.WATER.defaultBlockState())
                .computeFluid(0, -56, 0).at(-56).is(Blocks.LAVA),
                "26.3 had lava under the noodle sea level - the behaviour removed here");
    }

    @Test
    void flatDimensionHasNoLavaAndKeepsItsFluidLevel() {
        // flatRouter() leaves density > 0 below y=64, so the picker only decides y > 64 in practice;
        // still, the wrapped picker must never answer lava, and its sea surface stays at 0.
        NoiseGeneratorSettings flat = settings(Blocks.WATER.defaultBlockState(), 0);
        DeepLavaSeas.register(flat);
        Aquifer.FluidPicker wrapped = DeepLavaSeas.wrap(flat,
                vanillaPicker(0, Blocks.WATER.defaultBlockState()));
        for (int y : ys()) {
            assertFalse(wrapped.computeFluid(0, y, 0).at(y).is(Blocks.LAVA));
        }
        assertTrue(wrapped.computeFluid(0, -1, 0).at(-1).is(Blocks.WATER));
        assertTrue(wrapped.computeFluid(0, 0, 0).at(0).isAir());
    }

    // ---------------------------------------------------------------------------------------
    // (c) lava default fluid: byte-for-byte the vanilla picker
    // ---------------------------------------------------------------------------------------

    @Test
    void lavaDefaultFluidKeepsTheVanillaPickerPointForPoint() {
        for (int seaLevel : new int[] {32, 0, -55, -64}) {
            NoiseGeneratorSettings settings = settings(Blocks.LAVA.defaultBlockState(), seaLevel);
            DeepLavaSeas.register(settings);
            Aquifer.FluidPicker vanilla = vanillaPicker(seaLevel, Blocks.LAVA.defaultBlockState());
            Aquifer.FluidPicker wrapped = DeepLavaSeas.wrap(settings, vanilla);
            assertSame(vanilla, wrapped,
                    "a lava default fluid must keep the 26.3 picker instance, seaLevel=" + seaLevel);
            for (int y : ys()) {
                assertEquals(vanilla.computeFluid(0, y, 0).at(y),
                        wrapped.computeFluid(0, y, 0).at(y),
                        "lava dimension differs at y=" + y + " (seaLevel=" + seaLevel + ")");
            }
        }
        // The lava sea below -54 is still there (a lava dimension keeps its lava sea).
        NoiseGeneratorSettings netherLike = settings(Blocks.LAVA.defaultBlockState(), 32);
        DeepLavaSeas.register(netherLike);
        Aquifer.FluidPicker wrapped = DeepLavaSeas.wrap(netherLike,
                vanillaPicker(32, Blocks.LAVA.defaultBlockState()));
        assertTrue(wrapped.computeFluid(0, -55, 0).at(-55).is(Blocks.LAVA));
        assertTrue(wrapped.computeFluid(0, -64, 0).at(-64).is(Blocks.LAVA));
    }

    // ---------------------------------------------------------------------------------------
    // (e) vanilla presets are never wrapped (identity registration)
    // ---------------------------------------------------------------------------------------

    @Test
    void vanillaOverworldAndNetherStyleSettingsAreNotWrapped() {
        // These are the record shapes of NoiseGeneratorSettings.OVERWORLD / NETHER. They are registry
        // holders on a live server and are never passed to register(), so the identity registry
        // cannot contain them; an equal-by-content object must stay vanilla.
        NoiseGeneratorSettings overworldLike = settings(Blocks.WATER.defaultBlockState(), 63);
        NoiseGeneratorSettings netherLike = settings(Blocks.LAVA.defaultBlockState(), 32);
        Aquifer.FluidPicker overworldPicker = vanillaPicker(63, Blocks.WATER.defaultBlockState());
        Aquifer.FluidPicker netherPicker = vanillaPicker(32, Blocks.LAVA.defaultBlockState());
        assertSame(overworldPicker, DeepLavaSeas.wrap(overworldLike, overworldPicker));
        assertSame(netherPicker, DeepLavaSeas.wrap(netherLike, netherPicker));
        // The vanilla deep lava sea is part of that preserved behaviour.
        assertTrue(overworldPicker.computeFluid(0, -55, 0).at(-55).is(Blocks.LAVA));
        assertTrue(overworldPicker.computeFluid(0, -54, 0).at(-54).is(Blocks.WATER));
        assertTrue(netherPicker.computeFluid(0, -64, 0).at(-64).is(Blocks.LAVA));
    }

    // ---------------------------------------------------------------------------------------
    // (f) the worldgen.deepLavaSea debug switch
    // ---------------------------------------------------------------------------------------

    @Test
    void debugSwitchRestoresTheVanillaDeepLavaSeaAtRegistrationTime() {
        String previous = System.getProperty(DeepLavaSeas.PROPERTY);
        try {
            System.setProperty(DeepLavaSeas.PROPERTY, "true");
            DeepLavaSeas.clearConfigCacheForTests();
            NoiseGeneratorSettings kept = settings(Blocks.WATER.defaultBlockState(), 0);
            DeepLavaSeas.registerRandomDimension(kept);
            assertFalse(DeepLavaSeas.isRegistered(kept),
                    "worldgen.deepLavaSea=true must keep the 26.3 deep lava sea");
            Aquifer.FluidPicker vanilla = vanillaPicker(0, Blocks.WATER.defaultBlockState());
            assertSame(vanilla, DeepLavaSeas.wrap(kept, vanilla));
            assertTrue(vanilla.computeFluid(0, -55, 0).at(-55).is(Blocks.LAVA));

            System.setProperty(DeepLavaSeas.PROPERTY, "false");
            DeepLavaSeas.clearConfigCacheForTests();
            NoiseGeneratorSettings fixed = settings(Blocks.WATER.defaultBlockState(), 0);
            DeepLavaSeas.registerRandomDimension(fixed);
            assertTrue(DeepLavaSeas.isRegistered(fixed),
                    "worldgen.deepLavaSea=false (the default) must register the settings");
            Aquifer.FluidPicker wrapped = DeepLavaSeas.wrap(fixed,
                    vanillaPicker(0, Blocks.WATER.defaultBlockState()));
            assertTrue(wrapped.computeFluid(0, -55, 0).at(-55).is(Blocks.WATER));
        } finally {
            if (previous == null) {
                System.clearProperty(DeepLavaSeas.PROPERTY);
            } else {
                System.setProperty(DeepLavaSeas.PROPERTY, previous);
            }
            DeepLavaSeas.clearConfigCacheForTests();
        }
    }

    @Test
    void configBooleanSyntaxMatchesInfinityConfig() {
        assertEquals(Boolean.TRUE, DeepLavaSeas.parseBoolean("true"));
        assertEquals(Boolean.TRUE, DeepLavaSeas.parseBoolean("  TRUE  "));
        assertEquals(Boolean.FALSE, DeepLavaSeas.parseBoolean("false"));
        assertEquals(Boolean.FALSE, DeepLavaSeas.parseBoolean(" FALSE\n"));
        assertNull(DeepLavaSeas.parseBoolean(null));
        assertNull(DeepLavaSeas.parseBoolean(""));
        assertNull(DeepLavaSeas.parseBoolean("yes"),
                "a malformed value must fall through to the documented default (false)");
        assertEquals("infinity." + DeepLavaSeas.KEY, DeepLavaSeas.PROPERTY);
    }

    // ---------------------------------------------------------------------------------------
    // The vanilla constants the decision is built on (documentation-as-test)
    // ---------------------------------------------------------------------------------------

    @Test
    void theVanillaHardCodedLavaLevelIsMinus54() {
        assertEquals(-54, DeepLavaSeas.VANILLA_LAVA_LEVEL,
                "NoiseBasedChunkGenerator#createFluidPicker uses new FluidStatus(-54, LAVA)");
        // min(-54, seaLevel) is the vanilla lava boundary for every sea level >= -54.
        for (int seaLevel : new int[] {127, 63, 32, 0, -53, -54}) {
            assertEquals(-54, Math.min(-54, seaLevel));
        }
    }
}
