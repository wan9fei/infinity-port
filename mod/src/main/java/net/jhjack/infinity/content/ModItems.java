package net.jhjack.infinity.content;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/**
 * Items added by M6a: the two 20w14 "easter egg" items plus the {@link BlockItem}s for every new
 * block (26.3 does not synthesize block items automatically).
 *
 * <p>Everything is also injected into vanilla creative tabs through Fabric's
 * {@link CreativeModeTabEvents} (the 26.3 name of the old {@code ItemGroupEvents}); 20w14 did not
 * add a custom tab.
 */
public final class ModItems {

    public static final ResourceKey<Item> FINE_ITEM_KEY = key("fine_item");
    public static final ResourceKey<Item> FOOTPRINT_KEY = key("footprint");
    public static final ResourceKey<Item> BOOK_BOX_ITEM_KEY = key("book_box");
    public static final ResourceKey<Item> NETHERITE_STAIRS_ITEM_KEY = key("netherite_stairs");
    public static final ResourceKey<Item> CURSOR_ITEM_KEY = key("cursor");
    public static final ResourceKey<Item> ZONE_ITEM_KEY = key("zone");
    public static final ResourceKey<Item> ANT_ITEM_KEY = key("ant");

    public static Item FINE_ITEM;
    public static Item FOOTPRINT;
    public static BlockItem BOOK_BOX_ITEM;
    public static BlockItem NETHERITE_STAIRS_ITEM;
    public static BlockItem CURSOR_ITEM;
    public static BlockItem ZONE_ITEM;
    public static BlockItem ANT_ITEM;

    private static final ResourceKey<CreativeModeTab> BUILDING_BLOCKS = tab("building_blocks");
    private static final ResourceKey<CreativeModeTab> FUNCTIONAL_BLOCKS = tab("functional_blocks");
    private static final ResourceKey<CreativeModeTab> INGREDIENTS = tab("ingredients");

    private ModItems() {}

    private static ResourceKey<Item> key(String path) {
        return ResourceKey.create(Registries.ITEM, InfinityMod.id(path));
    }

    private static ResourceKey<CreativeModeTab> tab(String path) {
        return ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                Identifier.withDefaultNamespace(path));
    }

    private static Item.Properties properties(ResourceKey<Item> key) {
        return new Item.Properties().setId(key);
    }

    private static BlockItem blockItem(Block block, ResourceKey<Item> key) {
        return Registry.register(BuiltInRegistries.ITEM, key,
                new BlockItem(block, properties(key).useBlockDescriptionPrefix()));
    }

    /** Must run after {@link ModBlocks#register()}. */
    public static void register() {
        FINE_ITEM = Registry.register(BuiltInRegistries.ITEM, FINE_ITEM_KEY,
                new Item(properties(FINE_ITEM_KEY)));
        FOOTPRINT = Registry.register(BuiltInRegistries.ITEM, FOOTPRINT_KEY,
                new Item(properties(FOOTPRINT_KEY)));

        BOOK_BOX_ITEM = blockItem(ModBlocks.BOOK_BOX, BOOK_BOX_ITEM_KEY);
        NETHERITE_STAIRS_ITEM = blockItem(ModBlocks.NETHERITE_STAIRS, NETHERITE_STAIRS_ITEM_KEY);
        CURSOR_ITEM = blockItem(ModBlocks.CURSOR, CURSOR_ITEM_KEY);
        ZONE_ITEM = blockItem(ModBlocks.ZONE, ZONE_ITEM_KEY);
        ANT_ITEM = blockItem(ModBlocks.ANT, ANT_ITEM_KEY);

        registerCreativeTabEntries();
    }

    private static void registerCreativeTabEntries() {
        CreativeModeTabEvents.modifyOutputEvent(BUILDING_BLOCKS)
                .register(output -> output.accept(NETHERITE_STAIRS_ITEM));

        CreativeModeTabEvents.modifyOutputEvent(FUNCTIONAL_BLOCKS).register(output -> {
            output.accept(BOOK_BOX_ITEM);
            output.accept(ANT_ITEM);
            output.accept(CURSOR_ITEM);
            output.accept(ZONE_ITEM);
        });

        CreativeModeTabEvents.modifyOutputEvent(INGREDIENTS).register(output -> {
            output.accept(FINE_ITEM);
            output.accept(FOOTPRINT);
        });
    }
}
