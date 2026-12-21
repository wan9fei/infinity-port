package net.jhjack.infinity.worldgen.random;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** A seeded permutation of the complete configured terrain pool, shared by all sites of a dimension. */
final class MegastructureMaterials {
    private static final BlockState[] LIGHTS = MegastructureLights.states();
    private static final BlockState[] FIXED_LIGHTS = MegastructureLights.stableStates();
    private static final int[] BUILDING = {WALL, FRAME, TRIM, DARK, ROOF, ACCENT, STAIR, RETURN};
    private final BlockState[] terrain;

    MegastructureMaterials(long seed) {
        var pool = GeneratorSpec.groundPool();
        var states = new ArrayList<BlockState>(pool.size());
        for (String name : pool) {
            var state = BlockMapper.resolve(name);
            // Player-placed leaves survive without a nearby log. Preserve their material here too.
            if (state.getBlock() instanceof LeavesBlock) state = state.setValue(LeavesBlock.PERSISTENT, true);
            states.add(state);
        }
        Collections.shuffle(states, new Random(Seeds.mix64(seed)));
        terrain = states.toArray(BlockState[]::new);
    }

    // A coprime stride visits the whole pool before a role repeats across biomes.
    private static int pick(long seed, int biome, int n) {
        long bits = Seeds.mix64(seed);
        int step = n / 3 + (int) ((bits >>> 33) % Math.max(1, n / 3));
        while (gcd(step, n) != 1) step++;
        return Math.floorMod(Math.floorMod(bits, n) + biome * step, n);
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int r = a % b;
            a = b;
            b = r;
        }
        return a;
    }

    BlockState[] palette(long site, int biome, boolean turned) {
        var states = new BlockState[BACKING_LIGHT + 1];
        int start = pick(site, biome, terrain.length);
        for (int i = 0; i < BUILDING.length; i++) {
            states[BUILDING[i]] = terrain[(start + i * terrain.length / BUILDING.length) % terrain.length];
        }
        int full = pick(site + 19, biome, MegastructureGlazing.fullCount());
        int facade = pick(site + 37, biome, MegastructureGlazing.facadeCount());
        states[GLASS] = MegastructureGlazing.full(full);
        states[CLEAR] = MegastructureGlazing.full((full + MegastructureGlazing.fullCount() / 2)
                % MegastructureGlazing.fullCount());
        states[WINDOW_X] = MegastructureGlazing.facade(facade, !turned);
        states[WINDOW_Z] = MegastructureGlazing.facade(facade, turned);
        states[LAMP] = LIGHTS[pick(site + 59, biome, LIGHTS.length)];
        states[BACKING_LIGHT] = FIXED_LIGHTS[pick(site + 73, biome, FIXED_LIGHTS.length)];
        return states;
    }
}
