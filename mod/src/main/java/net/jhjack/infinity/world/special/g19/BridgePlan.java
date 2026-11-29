package net.jhjack.infinity.world.special.g19;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;

/**
 * The pure layout maths of 20w14inf's {@code G19} ({@code /warp bridges}): a random end-stone bridge
 * above every chunk.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * G19.Generator.applyBiomeDecoration(WorldGenRegion region) {
 *     int i = region.getCenterX(), j = region.getCenterZ();
 *     BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(16 * i + 5, 0, 16 * j + 5);
 *     StructurePlaceSettings settings = new StructurePlaceSettings();
 *     for (int l = 0; l &lt; 32; l++) {                 // 32 leg pieces, 4 blocks apart
 *         legs.placeInWorld(region, pos, pos, settings, 20);
 *         pos.move(0, 4, 0);
 *     }
 *     center.placeInWorld(region, pos, pos, settings, 20);   // pos.y == 128 now
 *     WorldgenRandom random = new WorldgenRandom();
 *     random.setBaseChunkSeed(2 * i, 2 * j - 1);
 *     if (random.nextBoolean()) { pos.set(16*i + 10, 128, 16*j + 4);  side(.., CLOCKWISE_180); }
 *     random.setBaseChunkSeed(2 * i, 2 * j + 1);
 *     if (random.nextBoolean()) { pos.set(16*i + 5,  128, 16*j + 11); side(.., NONE); }
 *     random.setBaseChunkSeed(2 * i - 1, 2 * j);
 *     if (random.nextBoolean()) { pos.set(16*i + 4,  128, 16*j + 5);  side(.., CLOCKWISE_90); }
 *     random.setBaseChunkSeed(2 * i + 1, 2 * j);
 *     if (random.nextBoolean()) { pos.set(16*i + 11, 128, 16*j + 10); side(.., COUNTERCLOCKWISE_90); }
 * }
 * </pre>
 *
 * <p>So every chunk gets a 32 × 4 = 128 block tall stack of {@code b_legs}, a {@code b_center} on top
 * at y = 128 (deck at y = 130, because {@code b_center} is 5 tall with a floor at local y = 2), and up
 * to four {@code b_side} arms whose direction comes from {@code setBaseChunkSeed(2i±1, 2j±1)}
 * booleans. The result is a world-wide 16-block grid of bridge nodes joined by random arms.
 *
 * <p>{@link #arms(int, int)} reproduces exactly those four boolean draws with 1.16's seed formula
 * ({@code WorldgenRandom.setBaseChunkSeed(i, j) = i*341873128712 + j*132897987541}), so the port's
 * arm layout is the original one.
 */
public final class BridgePlan {

    /** {@code for (int l = 0; l < 32; l++)}. */
    public static final int LEGS = 32;
    /** {@code blockpos$mutableblockpos.move(0, 4, 0)}. */
    public static final int LEG_STEP_Y = 4;
    /** Where the leg stack ends and {@code b_center} starts: {@code 32 * 4}. */
    public static final int CENTRE_Y = LEGS * LEG_STEP_Y;

    /** {@code b_center} is 5 blocks tall with its floor at template-local y = 2. */
    public static final int DECK_OFFSET_Y = 2;
    /** The walkable deck of the original: {@code G19}'s "bridge deck at Y=130". */
    public static final int DECK_Y = CENTRE_Y + DECK_OFFSET_Y;

    /** {@code 16 * i + 5}: the leg/centre anchor of a chunk. */
    public static final int ANCHOR_OFFSET = 5;

    /** The three templates of the original ({@code G19.java:63-72}). */
    public static final Identifier LEGS_TEMPLATE = InfinityMod.id("b_legs");
    public static final Identifier CENTRE_TEMPLATE = InfinityMod.id("b_center");
    public static final Identifier SIDE_TEMPLATE = InfinityMod.id("b_side");

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers. */
    private static final long CHUNK_SEED_X = 341873128712L;
    private static final long CHUNK_SEED_Z = 132897987541L;

    /**
     * One of the four arms of {@code G19}: where it is anchored and how it is rotated.
     *
     * <p>The seed pair of each arm is the {@code (2i + dx, 2j + dz)} of the original's
     * {@code setBaseChunkSeed} calls, in the original's order.
     */
    public enum Arm {
        /** {@code (16i+10, 128, 16j+4)}, {@code CLOCKWISE_180}, seed {@code (2i, 2j-1)}. */
        POSITIVE_X(10, 4, Rotation.CLOCKWISE_180, 0, -1),
        /** {@code (16i+5, 128, 16j+11)}, {@code NONE}, seed {@code (2i, 2j+1)}. */
        POSITIVE_Z(5, 11, Rotation.NONE, 0, 1),
        /** {@code (16i+4, 128, 16j+5)}, {@code CLOCKWISE_90}, seed {@code (2i-1, 2j)}. */
        NEGATIVE_X(4, 5, Rotation.CLOCKWISE_90, -1, 0),
        /** {@code (16i+11, 128, 16j+10)}, {@code COUNTERCLOCKWISE_90}, seed {@code (2i+1, 2j)}. */
        NEGATIVE_Z(11, 10, Rotation.COUNTERCLOCKWISE_90, 1, 0);

        private final int offsetX;
        private final int offsetZ;
        private final Rotation rotation;
        private final int seedDx;
        private final int seedDz;

        Arm(int offsetX, int offsetZ, Rotation rotation, int seedDx, int seedDz) {
            this.offsetX = offsetX;
            this.offsetZ = offsetZ;
            this.rotation = rotation;
            this.seedDx = seedDx;
            this.seedDz = seedDz;
        }

        /** The arm's x anchor inside the chunk ({@code 16i + offsetX}). */
        public int blockX(int chunkX) {
            return chunkX * 16 + offsetX;
        }

        /** The arm's z anchor inside the chunk ({@code 16j + offsetZ}). */
        public int blockZ(int chunkZ) {
            return chunkZ * 16 + offsetZ;
        }

        /** The rotation of the {@code b_side} piece. */
        public Rotation rotation() {
            return rotation;
        }

        /** {@code 2i + dx}. */
        public int seedX(int chunkX) {
            return 2 * chunkX + seedDx;
        }

        /** {@code 2j + dz}. */
        public int seedZ(int chunkZ) {
            return 2 * chunkZ + seedDz;
        }
    }

    private BridgePlan() {}

    /** 1.16 {@code WorldgenRandom#setBaseChunkSeed(int, int)}. */
    public static long baseSeed(int x, int z) {
        return (long) x * CHUNK_SEED_X + (long) z * CHUNK_SEED_Z;
    }

    /** The single boolean draw of one arm: {@code RandomSource.create(seed).nextBoolean()}. */
    public static boolean drawsArm(int seedX, int seedZ) {
        return RandomSource.create(baseSeed(seedX, seedZ)).nextBoolean();
    }

    /** The arms of one chunk, in the original's draw order. */
    public static Set<Arm> arms(int chunkX, int chunkZ) {
        EnumSet<Arm> arms = EnumSet.noneOf(Arm.class);
        for (Arm arm : Arm.values()) {
            if (drawsArm(arm.seedX(chunkX), arm.seedZ(chunkZ))) {
                arms.add(arm);
            }
        }
        return Collections.unmodifiableSet(arms);
    }

    /** The y of the {@code leg}-th leg piece ({@code leg * 4}). */
    public static int legY(int leg) {
        return leg * LEG_STEP_Y;
    }
}
