package net.jhjack.infinity.world.special.g03;

import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/**
 * One end ship of the fleet — the port of {@code G03.ShipPiece}.
 *
 * <h2>Original</h2>
 * <pre>
 * G03.ShipPiece extends TemplateStructurePiece {
 *     private static final ResourceLocation END_SHIP = new ResourceLocation("end_city/ship");
 *     ShipPiece(StructureManager manager, BlockPos pos) {
 *         super(StructurePieceType.FLEET_PIECE, 0);
 *         this.c = pos;                                     // template position
 *         this.configure(manager);
 *     }
 *     private void configure(StructureManager manager) {
 *         StructurePlaceSettings settings = new StructurePlaceSettings()
 *             .addProcessor(BlockIgnoreProcessor.STRUCTURE_AND_AIR)
 *             .setIgnoreEntities(true);
 *         this.a(manager.getOrCreate(END_SHIP), this.c, settings);
 *     }
 *     protected void handleDataMarker(String s, BlockPos pos, ..) {
 *         if (s.startsWith("Chest")) {
 *             BlockPos below = pos.below();
 *             if (box.isInside(below)) RandomizableContainerBlockEntity.setLootTable(.., below, FLEET_ORDERS);
 *         }
 *     }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * {@code TemplateStructurePiece} still exists with the same shape (template manager + settings +
 * template position), and 26.3's {@code TemplateStructurePiece#postProcess} still clips the placement
 * to the writable box of the chunk and then dispatches the template's {@code DATA} structure blocks to
 * {@link #handleDataMarker}. That is what makes the fleet possible without 20w14's cross-chunk
 * structure generation: a chunk can place the slice of every ship that reaches into it.
 *
 * <p>The loot table of the original is replaced by writing the finished {@link FleetOrders} book into
 * the chest's block entity (26.3 has no custom loot function, and the book content is a pure function
 * of the RNG). The chest is the block <i>below</i> the {@code Chest} marker, exactly like the
 * original.
 */
public final class ShipPiece extends TemplateStructurePiece {

    /** The template is never rotated in the fleet (20w14 passes default settings too). */
    public static StructurePlaceSettings shipSettings() {
        return new StructurePlaceSettings()
                .addProcessor(BlockIgnoreProcessor.STRUCTURE_AND_AIR)
                .setIgnoreEntities(true);
    }

    /** Creates a piece whose template position is the given ship anchor. */
    public ShipPiece(StructureTemplateManager manager, BlockPos anchor) {
        super(ShipStructures.PIECE_TYPE, 0, manager, ShipGrid.TEMPLATE,
                ShipGrid.TEMPLATE.toString(), shipSettings(), anchor);
    }

    /** Re-creates a piece from chunk NBT (unused by the fleet, needed for the structure codec). */
    public ShipPiece(StructureTemplateManager manager, CompoundTag tag) {
        super(ShipStructures.PIECE_TYPE, tag, manager, identifier -> shipSettings());
    }

    /**
     * {@code Chest} markers become fleet-orders chests; every other marker ({@code Elytra},
     * {@code Sentry}) is simply cleared, which is what the original does by only handling
     * {@code Chest} (the ship therefore never ships an elytra).
     */
    @Override
    protected void handleDataMarker(String marker, BlockPos pos, ServerLevelAccessor level,
                                    RandomSource random, BoundingBox box) {
        if (!marker.startsWith("Chest")) {
            return;
        }
        BlockPos chestPos = pos.below();
        if (!box.isInside(chestPos)) {
            return;
        }
        if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            int slot = random.nextInt(chest.getContainerSize());
            chest.setItem(slot, FleetOrders.book(random));
            chest.setChanged();
            if (FILLED.incrementAndGet() <= 12) {
                InfinityMod.LOGGER.info("[g03] fleet_orders chest at ({},{},{}) slot {}",
                        chestPos.getX(), chestPos.getY(), chestPos.getZ(), slot);
            }
        }
    }

    /** Diagnostics: how many fleet-orders chests this session filled (INFO for the first 12). */
    private static final java.util.concurrent.atomic.AtomicInteger FILLED =
            new java.util.concurrent.atomic.AtomicInteger();

    /** The template this piece places, after the manager resolved it (empty if missing). */
    public StructureTemplate template() {
        return template;
    }
}
