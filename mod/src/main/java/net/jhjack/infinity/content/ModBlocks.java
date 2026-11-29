package net.jhjack.infinity.content;

import java.util.Set;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Blocks added by the 20w14infinity port.
 *
 * <p>M3 registered {@code infinity:neither_portal} (the "Funky Portal"). M6a adds the remaining
 * 20w14 content blocks:
 *
 * <ul>
 *   <li>{@code book_box} — coordinate-seeded written books (see {@link BookBoxBlock}),
 *   <li>{@code netherite_stairs} — "Swaggiest stairs ever",
 *   <li>{@code cursor} — decorative animated block,
 *   <li>{@code zone} — "Leftover"; behaviour is M6c but the class exists now,
 *   <li>{@code ant} — "An Ant"; Langton's Ant behaviour is M6c but the class exists now.
 * </ul>
 *
 * <p>26.3 requires every block's {@link BlockBehaviour.Properties} to carry its registry id via
 * {@link BlockBehaviour.Properties#setId(ResourceKey)}; blocks without one fail to construct.
 */
public final class ModBlocks {

    /** {@code infinity:neither_portal} block key, also reused for its block entity type. */
    public static final ResourceKey<Block> NEITHER_PORTAL_KEY = key("neither_portal");
    public static final ResourceKey<Block> BOOK_BOX_KEY = key("book_box");
    public static final ResourceKey<Block> NETHERITE_STAIRS_KEY = key("netherite_stairs");
    public static final ResourceKey<Block> CURSOR_KEY = key("cursor");
    public static final ResourceKey<Block> ZONE_KEY = key("zone");
    public static final ResourceKey<Block> ANT_KEY = key("ant");

    public static InfinityPortalBlock NEITHER_PORTAL;
    public static BlockEntityType<InfinityPortalEntity> NEITHER_PORTAL_ENTITY;

    public static BookBoxBlock BOOK_BOX;
    public static ModStairBlock NETHERITE_STAIRS;
    public static Block CURSOR;
    public static ZoneBlock ZONE;
    public static AntBlock ANT;

    private ModBlocks() {}

    private static ResourceKey<Block> key(String path) {
        return ResourceKey.create(Registries.BLOCK, InfinityMod.id(path));
    }

    /** Must run once during {@link net.fabricmc.api.ModInitializer#onInitialize()} on both sides. */
    public static void register() {
        NEITHER_PORTAL = Registry.register(
                BuiltInRegistries.BLOCK,
                NEITHER_PORTAL_KEY,
                new InfinityPortalBlock(BlockBehaviour.Properties.of()
                        .noCollision()
                        .strength(-1.0F)
                        .lightLevel(state -> 11)
                        .noLootTable()
                        .sound(SoundType.GLASS)
                        .setId(NEITHER_PORTAL_KEY)));

        NEITHER_PORTAL_ENTITY = Registry.register(
                BuiltInRegistries.BLOCK_ENTITY_TYPE,
                NEITHER_PORTAL_KEY.identifier(),
                new BlockEntityType<>(InfinityPortalEntity::new, Set.of(NEITHER_PORTAL)));

        // 20w14: Material.WOOD, strength 1.5, SoundType.WOOD. The blockstate declares facing only.
        BOOK_BOX = Registry.register(
                BuiltInRegistries.BLOCK,
                BOOK_BOX_KEY,
                new BookBoxBlock(BlockBehaviour.Properties.of()
                        .strength(1.5F)
                        .sound(SoundType.WOOD)
                        .setId(BOOK_BOX_KEY)));

        // 20w14: StairBlock(NETHERITE_BLOCK.defaultBlockState(), copy(NETHERITE_BLOCK)) -> 50 / 1200.
        NETHERITE_STAIRS = Registry.register(
                BuiltInRegistries.BLOCK,
                NETHERITE_STAIRS_KEY,
                new ModStairBlock(Blocks.NETHERITE_BLOCK.defaultBlockState(),
                        BlockBehaviour.Properties.ofFullCopy(Blocks.NETHERITE_BLOCK)
                                .setId(NETHERITE_STAIRS_KEY)));

        // 20w14: Material.STONE + DyeColor.GREEN, strength 1.8; purely decorative.
        CURSOR = Registry.register(
                BuiltInRegistries.BLOCK,
                CURSOR_KEY,
                new Block(BlockBehaviour.Properties.of()
                        .strength(1.8F)
                        .sound(SoundType.STONE)
                        .setId(CURSOR_KEY)));

        // 20w14: Material.BARRIER, strength(-1, 3600000.8), no collision/occlusion, no drops,
        // never a valid spawn, always view-blocking.
        ZONE = Registry.register(
                BuiltInRegistries.BLOCK,
                ZONE_KEY,
                new ZoneBlock(BlockBehaviour.Properties.of()
                        .strength(-1.0F, 3600000.8F)
                        .noCollision()
                        .noOcclusion()
                        .noLootTable()
                        .isValidSpawn((state, level, pos, type) -> false)
                        .isViewBlocking((state, level, pos, box) -> true)
                        .sound(SoundType.STONE)
                        .setId(ZONE_KEY)));

        // 20w14: Material.HEAVY_METAL, WET_GRASS, strength(-1, 3600000), no drops.
        ANT = Registry.register(
                BuiltInRegistries.BLOCK,
                ANT_KEY,
                new AntBlock(BlockBehaviour.Properties.of()
                        .strength(-1.0F, 3600000.0F)
                        .noLootTable()
                        .sound(SoundType.WET_GRASS)
                        .setId(ANT_KEY)));
    }
}
