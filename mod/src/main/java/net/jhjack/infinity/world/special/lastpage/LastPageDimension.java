package net.jhjack.infinity.world.special.lastpage;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code LastPage} — the hidden message dimension (id
 * {@link SpecialDimensionIds#LAST_PAGE}, 1791460938).
 *
 * <p>Reached in the original by typing the phrase that hashes to this id
 * ({@link LastPageMessage#PASSPHRASE}); the dimension then decrypts that phrase and prints the
 * message in grass blocks at y=20, or — with any other text — prints
 * <i>"Uh uh uh! You didn't say the magic word!"</i>. The port always uses the canonical phrase (26.3's
 * framework routes dimensions by id only, see {@link LastPageMessage}), keeps the wrong-passphrase
 * branch, and prints the decoded text with the snapshot's own 8×8 block font
 * ({@link LastPageFont}).
 *
 * <h2>DimensionType</h2>
 * The original is a {@code SpecialDimensionBase(level, type, 1.0F)}: a 1.16 0..255 world, sky light,
 * no ceiling, {@code ambientLight = 1.0}, time of day fixed at 12000. The port builds the same
 * 0..255 shape from the overworld template. A literal fixed noon is not expressible with 26.3's
 * {@code DimensionType} helpers (the framework's {@code createSpecial} keeps {@code hasFixedTime =
 * false} on purpose, and 26.3's {@code hasFixedTime} means "no day cycle" rather than "noon"), so the
 * port leaves the normal day cycle and documents the difference.
 *
 * <h2>Spawn</h2>
 * The original's {@code getSpawnHeight()} is 30, which in 26.3 would make the framework's
 * {@code SpawnFinder} find no floor at all (a void world) and lay a platform at y=1, far below the
 * message. The port instead arrives on the first grass block of the message itself
 * ({@link LastPageMessage#spawnPoint()}); only when the message has no pixel at all does it fall back
 * to (0, 30, 0) with a 3×3 platform.
 */
public final class LastPageDimension implements SpecialDimension {

    /** 1.16 world bottom. */
    public static final int MIN_Y = 0;
    /** 1.16 world height (the original is a {@code NoneGeneratorSettings} world). */
    public static final int HEIGHT = 256;
    /** The whole height is logical for a void dimension. */
    public static final int LOGICAL_HEIGHT = 256;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}. */
    public static final float AMBIENT_LIGHT = 1.0F;

    private static final LastPageDimension INSTANCE = new LastPageDimension();

    private LastPageDimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}; registers the instance and the codec. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    public static LastPageDimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.LAST_PAGE;
    }

    @Override
    public String name() {
        return "lastpage";
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        return DimensionTypeFactory.createSpecial(base, MIN_Y, HEIGHT, LOGICAL_HEIGHT,
                AMBIENT_LIGHT, /*hasCeiling=*/false, /*hasSkyLight=*/true, base.attributes());
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The original uses a(THE_VOID): the passed source is intentionally ignored (the framework
        // hands void dimensions a plains placeholder, see SpecialDimension#usesGeneratedBiomes).
        return LastPageGenerator.withVoidBiome(
                server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    /** The first block of the message, so the player arrives on the page instead of falling. */
    @Override
    public BlockPos spawn() {
        BlockPos point = LastPageMessage.spawnPoint();
        if (point != null) {
            return point;
        }
        return new BlockPos(0, LastPageMessage.ORIGINAL_SPAWN_HEIGHT, 0);
    }

    /** Only the fallback spawn (no message) needs a platform. */
    @Override
    public boolean platformAtSpawn() {
        return LastPageMessage.spawnPoint() == null;
    }

    /** A void world with a fixed biome: no {@code _generated} biomes or wrapper structures. */
    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }
}
