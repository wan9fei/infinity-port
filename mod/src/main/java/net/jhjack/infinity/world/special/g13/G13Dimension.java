package net.jhjack.infinity.world.special.g13;

import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * 20w14inf's {@code G13} — {@code /warp llama} (id {@link SpecialDimensionIds#G13}).
 *
 * <p>A {@code SpecialDimensionBase} void-shape world: every chunk is solid bedrock with one identical
 * 8x5x10 "peace room" template carved out at {@code y = 64..68} ({@link G13Rooms},
 * {@link G13LlamaGenerator}). The room is the full 20w14 content: quartz, light-blue concrete,
 * glowstone, white carpet, birch fences, a llama wearing a lime carpet, a {@code sunset} painting,
 * {@code RELAX!}/{@code ENJOY!} signs, a lit nether portal, and a hidden chest with the written book
 * <i>A Book</i> by <i>Developer</i> ({@code Nothing to solve}) — all inside
 * {@code data/infinity/structure/llama.nbt}, so nothing has to be rebuilt in Java.
 *
 * <h2>Fixed values (original)</h2>
 * <ul>
 *   <li>1.16 void-shaped {@code DimensionType}: {@code minY = 0}, {@code height = 256}, biome
 *       {@code the_void}, {@code ambientLight 1.0} (the whole bedrock world is lit);</li>
 *   <li>no fog ({@code isFoggyAt false}), unmodified fog colour;</li>
 *   <li>{@code getSpawnHeight() = 30}. In 1.16 the {@code mayRespawn() == false} spawn path pinned the
 *       player to {@code (0, 31, 0)} — <b>inside the solid bedrock</b> of this dimension. The port
 *       instead spawns in the (0, 0) room, on its carpet
 *       ({@link G13Rooms#spawnX()}, {@link G13Rooms#spawnY()}, {@link G13Rooms#spawnZ()}): the room
 *       is the only playable space and the book + portal puzzle starts there. This is the one
 *       deliberate gameplay deviation, documented in {@code BATCH-C-REPORT.md};</li>
 *   <li>{@code getTimeOfDay(i, f) = 12000.0F} in the original (frozen noon). As for G04, 26.3's
 *       {@code createSpecial} keeps {@code hasFixedTime = false}, so the port keeps the day cycle; a
 *       solid bedrock world has no sky to look at anyway.</li>
 * </ul>
 *
 * <h2>Template loading</h2>
 * {@link #createGenerator} runs on the server thread and is the only place that can see the
 * {@code StructureTemplateManager}, so the {@code llama} template is loaded eagerly there and handed
 * to the generator read-only (the original loaded it from
 * {@code createStructures}, which 26.3's generator API does not expose for this purpose).
 *
 * <p><b>Book → portal.</b> The written book inside the room is the 20w14 "A Book" Easter egg; the
 * book-in-portal mechanic itself is global (M3's {@code PortalLogic}), not part of this batch. Byte
 * identity note: 1.16 hashed the raw page JSON, while the port hashes 26.3's plain page text, so
 * throwing the book into the portal lands on a different id than the wiki's 709735702 — recorded as a
 * batch-C limitation rather than patched here (it would need {@code portal/**}, which is outside the
 * writable set).
 */
public final class G13Dimension implements SpecialDimension {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = G13Rooms.MIN_Y;
    /** 1.16 world height of this dimension. */
    public static final int HEIGHT = G13Rooms.GEN_DEPTH;
    /** The whole 256-block world is logical for a void dimension. */
    public static final int LOGICAL_HEIGHT = G13Rooms.GEN_DEPTH;
    /** {@code SpecialDimensionBase(level, type, 1.0F)}: the ambient light argument. */
    public static final float AMBIENT_LIGHT = 1.0F;

    private static final G13Dimension INSTANCE = new G13Dimension();

    private G13Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G13Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G13;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G13);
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
        StructureTemplate template;
        try {
            template = server.getStructureTemplateManager().getOrCreate(G13LlamaGenerator.TEMPLATE_ID);
            InfinityMod.LOGGER.info("[g13] loaded structure template {} (size={})",
                    G13LlamaGenerator.TEMPLATE_ID, template.getSize());
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[g13] could not load structure template {}: {}",
                    G13LlamaGenerator.TEMPLATE_ID, t.toString(), t);
            template = null;
        }
        return new G13LlamaGenerator(biomeSource, template);
    }

    @Override
    public BlockPos spawn() {
        return new BlockPos(G13Rooms.spawnX(), G13Rooms.spawnY(), G13Rooms.spawnZ());
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        return "G13Dimension[llama, id=" + id() + ", spawn=(" + G13Rooms.spawnX() + ", "
                + G13Rooms.spawnY() + ", " + G13Rooms.spawnZ() + ")]";
    }
}
