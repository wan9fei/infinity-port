package net.jhjack.infinity.world.special.g03;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

/**
 * The 26.3 runtime structure {@code infinity:ship}: 20w14's {@code G03.ShipFeature}.
 *
 * <h2>Why it exists</h2>
 * {@code G03}'s ships are placed by the fleet chunk generator itself ({@link G03FleetGenerator}),
 * because 20w14's {@code ShipFeature} starts one structure in <i>every even/even chunk</i> — a rule
 * no 26.3 {@code StructurePlacement} expresses. This class is the second half of the requirement:
 * 20w14's structure registry lists {@code ship} as entry 16, and a generated biome that draws that
 * index must get a real 26.3 structure to point at. {@code GeneratedStructureRegistry} therefore
 * registers this structure as {@code infinity:ship} and wraps it for the biome (see
 * {@code GeneratedStructureRegistry.ensureOne}).
 *
 * <h2>Behaviour</h2>
 * <ul>
 *   <li>candidate chunks: only even/even ({@code ShipGrid.isStructureChunk}), the port of
 *       {@code ShipFeature.isFeatureChunk};</li>
 *   <li>one start = three {@link ShipPiece}s at {@code (i*16+9, 50|100|150, j*16+9)}, exactly the
 *       piece list of {@code G03.ShipStart#generatePieces};</li>
 *   <li>each piece places {@code minecraft:end_city/ship} and fills the two {@code Chest} data
 *       markers with a {@code fleet_orders} book.</li>
 * </ul>
 *
 * <p>{@code G03} itself does not go through this structure (no vanilla structure set can place one
 * start per even/even chunk), it places the same {@link ShipPiece} directly — so both paths share the
 * template, the chest handling and therefore the resulting ships.
 */
public final class ShipStructure extends Structure {

    /** Codec of the structure; only the standard {@code StructureSettings} fields. */
    public static final com.mojang.serialization.MapCodec<ShipStructure> CODEC =
            Structure.simpleCodec(ShipStructure::new);

    /** Registered into {@code BuiltInRegistries.STRUCTURE_TYPE} as {@code infinity:ship}. */
    public static final StructureType<ShipStructure> TYPE = () -> CODEC;

    public ShipStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        ChunkPos chunkPos = context.chunkPos();
        if (!ShipGrid.isStructureChunk(chunkPos.x(), chunkPos.z())) {
            return Optional.empty();
        }
        int x = ShipGrid.anchorX(chunkPos.x());
        int z = ShipGrid.anchorZ(chunkPos.z());
        BlockPos start = new BlockPos(x, ShipGrid.LAYERS[0], z);
        return Optional.of(new GenerationStub(start, builder -> {
            for (int y : ShipGrid.LAYERS) {
                builder.addPiece(new ShipPiece(context.structureTemplateManager(), new BlockPos(x, y, z)));
            }
        }));
    }

    @Override
    public StructureType<?> type() {
        return TYPE;
    }

    @Override
    public String toString() {
        return "ShipStructure[" + biomes() + "]";
    }
}
