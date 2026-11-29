package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Every one of the 38 decorator draws must produce a usable placement pipeline.
 *
 * <p>The original builds a decorator configuration from the biome's RNG and then places the feature
 * 0..N times; a case that throws or produces an empty pipeline would silently delete that draw, so
 * this test sweeps all indices over a few hundred seeds. It also pins the two invariants the rest of
 * the port relies on: {@code nope} is the only empty pipeline, and every non-empty pipeline ends
 * with the biome filter (26.3 requires it to be last, otherwise a feature can leak into the
 * neighbouring biome).
 */
class DecoratorPaletteTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void everyDecoratorDrawProducesAPipeline() {
        for (int index = 0; index < DrawContext.DECORATOR_COUNT; index++) {
            for (int seed = 0; seed < 200; seed++) {
                var modifiers = DecoratorPalette.build(index, RandomSource.create(seed));
                assertNotNull(modifiers, "decorator " + index + " returned null");
                if (index == 0) {
                    assertTrue(modifiers.isEmpty(), "nope must place exactly once at the origin");
                } else {
                    assertFalse(modifiers.isEmpty(),
                            "decorator " + index + " produced no placement for seed " + seed);
                    assertEquals("BiomeFilter", modifiers.get(modifiers.size() - 1).getClass().getSimpleName(),
                            "decorator " + index + " must end with the biome filter");
                }
            }
        }
    }

    @Test
    void decoratorDrawsAreDeterministic() {
        for (int index = 0; index < DrawContext.DECORATOR_COUNT; index++) {
            var first = DecoratorPalette.build(index, RandomSource.create(1234));
            var second = DecoratorPalette.build(index, RandomSource.create(1234));
            assertEquals(first.size(), second.size());
            for (int i = 0; i < first.size(); i++) {
                assertEquals(signature(first.get(i)), signature(second.get(i)));
            }
        }
    }

    @Test
    void denseDecoratorsReallyAreDense() {
        // DUNGEONS is 10..49 positions per chunk; COUNT_HEIGHTMAP is 1..30. A regression to a
        // single CountPlacement.of(1) would make "a dungeon every few blocks" disappear.
        int dungeons = countOf(31);
        assertTrue(dungeons >= 10 && dungeons <= 49, "dungeons count was " + dungeons);
        int heightmap = countOf(1);
        assertTrue(heightmap >= 1 && heightmap <= 30, "count_heightmap count was " + heightmap);
    }

    /** The maximum of the first {@code CountPlacement}'s provider, or -1. */
    private static int countOf(int decorator) {
        var modifiers = DecoratorPalette.build(decorator, RandomSource.create(7));
        for (PlacementModifier modifier : modifiers) {
            if (modifier instanceof net.minecraft.world.level.levelgen.placement.CountPlacement count) {
                return count.count().maxInclusive();
            }
        }
        return -1;
    }

    private static String signature(PlacementModifier modifier) {
        return modifier.getClass().getSimpleName() + "|" + modifier;
    }

    // ---------------------------------------------------------------------------------------
    // shapeMaxCount clamp
    // ---------------------------------------------------------------------------------------

    @Test
    void theShapeCountCapLowersTheDungeonsCount() {
        // dungeons (index 31) places 10..49 times: exactly the multiplier the shape cap exists for.
        var modifiers = DecoratorPalette.build(31, RandomSource.create(7));
        var clamped = DecoratorPalette.clampCounts(modifiers, 6);
        var before = firstCount(modifiers);
        var after = firstCount(clamped);
        assertNotNull(before, "dungeons must have a CountPlacement");
        assertNotNull(after);
        assertEquals(6, after.count().maxInclusive());
        assertEquals(6, after.count().minInclusive());
        assertTrue(before.count().maxInclusive() > 6);
        // Everything else is untouched and the pipeline keeps its shape.
        assertEquals(modifiers.size(), clamped.size());
        assertEquals("BiomeFilter", clamped.get(clamped.size() - 1).getClass().getSimpleName());
    }

    @Test
    void theClampDoesNotMoveTheRandomStream() {
        // The clamp must lower the sampled value only; the provider still consumes the same draws, so
        // no other feature of the chunk moves. UniformInt is the interesting case (it consumes one
        // draw per sample, unlike the ConstantInt of the dungeons decorator).
        List<PlacementModifier> pipeline = List.of(
                CountPlacement.of(UniformInt.of(1, 49)), BiomeFilter.biome());
        List<PlacementModifier> clamped = DecoratorPalette.clampCounts(pipeline, 6);
        CountPlacement before = firstCount(pipeline);
        CountPlacement after = firstCount(clamped);
        assertNotNull(before);
        assertNotNull(after);
        assertEquals(1, before.count().minInclusive());
        assertEquals(49, before.count().maxInclusive());
        // Only the upper end is clamped: the provider can still sample 1.
        assertEquals(1, after.count().minInclusive());
        assertEquals(6, after.count().maxInclusive());

        RandomSource uncappedStream = RandomSource.create(99);
        RandomSource cappedStream = RandomSource.create(99);
        int raw = before.count(uncappedStream, BlockPos.ZERO);
        int capped = after.count(cappedStream, BlockPos.ZERO);
        assertEquals(Math.min(6, raw), capped, "the sampled count is clipped");
        // Same number of draws consumed: the next values of both streams are identical.
        assertEquals(uncappedStream.nextInt(), cappedStream.nextInt());
        assertEquals(uncappedStream.nextFloat(), cappedStream.nextFloat(), 0.0F);
    }

    @Test
    void aNonPositiveCapLeavesThePipelineAlone() {
        var modifiers = DecoratorPalette.build(31, RandomSource.create(7));
        assertSame(modifiers, DecoratorPalette.clampCounts(modifiers, 0));
        assertSame(modifiers, DecoratorPalette.clampCounts(modifiers, -1));
    }

    @Test
    void aCapAboveTheDrawIsANoOp() {
        var modifiers = DecoratorPalette.build(31, RandomSource.create(7));
        var clamped = DecoratorPalette.clampCounts(modifiers, 1000);
        // No CountPlacement needed clamping, so the very same immutable list comes back.
        assertSame(modifiers, clamped);
    }

    @Test
    void clampingPreservesEveryOtherModifierForAllDecorators() {
        for (int index = 0; index < DrawContext.DECORATOR_COUNT; index++) {
            var modifiers = DecoratorPalette.build(index, RandomSource.create(index * 31L + 5));
            var clamped = DecoratorPalette.clampCounts(modifiers, 2);
            assertEquals(modifiers.size(), clamped.size(), "decorator " + index + " changed size");
            for (int i = 0; i < modifiers.size(); i++) {
                PlacementModifier original = modifiers.get(i);
                if (original instanceof net.minecraft.world.level.levelgen.placement.CountPlacement count) {
                    // min(cap, original): a count that already fits is left exactly as it was.
                    assertEquals(Math.min(2, count.count().maxInclusive()),
                            firstCount(clamped).count().maxInclusive());
                } else {
                    assertEquals(signature(original), signature(clamped.get(i)),
                            "decorator " + index + " modifier " + i + " must be untouched");
                }
            }
        }
    }

    /** The first {@code CountPlacement} of a pipeline, or {@code null}. */
    private static net.minecraft.world.level.levelgen.placement.CountPlacement firstCount(
            java.util.List<PlacementModifier> modifiers) {
        for (PlacementModifier modifier : modifiers) {
            if (modifier instanceof net.minecraft.world.level.levelgen.placement.CountPlacement count) {
                return count;
            }
        }
        return null;
    }
}
