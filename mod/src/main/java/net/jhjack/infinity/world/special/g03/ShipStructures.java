package net.jhjack.infinity.world.special.g03;

import java.util.Optional;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.registry.RegistryBridge;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;

/**
 * Registers the port-supplied parts of 20w14's {@code ship} structure: the {@code StructureType} and
 * the {@code StructurePieceType} (both live in {@code BuiltInRegistries}, so they have to be
 * registered once), and the runtime {@code infinity:ship} entry inside a server's dynamic
 * {@code STRUCTURE} registry.
 *
 * <h2>Why not a data pack</h2>
 * 20w14's structure registry lists {@code ship} as index 16 and a generated biome can draw it. The
 * port's structure registry is the server's dynamic one, which {@code GeneratedStructureRegistry}
 * already extends at runtime for the per-biome wrappers; the ship delegate is registered the same way
 * (see {@code GeneratedStructureRegistry.ensureOne}). The {@code StructureType}/{@code
 * StructurePieceType} entries must exist first, hence {@link #registerTypes()}.
 *
 * <p>Both registration steps are idempotent so they can be triggered from
 * {@code G03Dimension.register()} (mod init, the only point where {@code BuiltInRegistries} are still
 * writable) and from the structure registry path.
 */
public final class ShipStructures {

    /** {@code infinity:ship} — the 26.3 id of 20w14's structure index 16. */
    public static final Identifier STRUCTURE_ID = InfinityMod.id("ship");

    /** {@code Registries.STRUCTURE} key of {@link #STRUCTURE_ID}. */
    public static final ResourceKey<Structure> STRUCTURE_KEY =
            ResourceKey.create(Registries.STRUCTURE, STRUCTURE_ID);

    /** {@code infinity:ship_piece} — the piece type of {@link ShipPiece}. */
    public static final Identifier PIECE_ID = InfinityMod.id("ship_piece");

    /** The template-piece type; {@code StructurePieceType.StructureTemplateType} takes a manager. */
    public static final StructurePieceType PIECE_TYPE =
            (StructurePieceType.StructureTemplateType) ShipPiece::new;

    private static volatile boolean typesRegistered;

    private ShipStructures() {}

    /**
     * Registers {@code infinity:ship} (structure type) and {@code infinity:ship_piece} (piece type)
     * into {@code BuiltInRegistries}.
     *
     * <p>Only does anything once the game bootstrapped its registries: the framework bootstrap also
     * runs in the plain-JVM unit tests, where {@code BuiltInRegistries} cannot even be initialised
     * ({@code "Not bootstrapped"}); touching it there would poison the class for the rest of the JVM.
     * Safe to call repeatedly.
     */
    public static void registerTypes() {
        if (typesRegistered) {
            return;
        }
        if (!isGameBootstrapped()) {
            return;
        }
        synchronized (ShipStructures.class) {
            if (typesRegistered) {
                return;
            }
            try {
                if (!BuiltInRegistries.STRUCTURE_TYPE.containsKey(STRUCTURE_ID)) {
                    Registry.register(BuiltInRegistries.STRUCTURE_TYPE, STRUCTURE_ID, ShipStructure.TYPE);
                }
                if (!BuiltInRegistries.STRUCTURE_PIECE.containsKey(PIECE_ID)) {
                    Registry.register(BuiltInRegistries.STRUCTURE_PIECE, PIECE_ID, PIECE_TYPE);
                }
                typesRegistered = true;
                InfinityMod.LOGGER.info("[g03] registered structure type {} and piece type {}",
                        STRUCTURE_ID, PIECE_ID);
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[g03] could not register the ship structure/piece type; "
                        + "the ship structure only works in memory", t);
            }
        }
    }

    /** True once the two built-in registrations above have run (diagnostics / tests). */
    public static boolean typesRegistered() {
        return typesRegistered;
    }

    /** True when the game bootstrapped its registries (never true in a plain unit-test JVM). */
    private static boolean isGameBootstrapped() {
        try {
            net.minecraft.server.Bootstrap.checkBootstrapCalled(
                    () -> "infinity ship structure type registration");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Returns the {@code infinity:ship} structure of {@code structures}, registering it on demand.
     *
     * @param structures the live {@code STRUCTURE} registry (server registry access)
     * @param biomes     a non-empty holder set for the structure's own {@code biomes()} field; the
     *                   {@code BiomeWrapperStructure} of a generated biome replaces it anyway, so the
     *                   set only has to be a valid (serialisable) one
     */
    public static Holder.Reference<Structure> ensureRegistered(Registry<Structure> structures,
                                                               HolderSet<Biome> biomes) {
        registerTypes();
        if (!typesRegistered) {
            // Only reachable when the built-in registries were not writable (they are frozen after
            // the game bootstrap, and this method runs on a live server). The structure itself still
            // works for generation; only a serialised registry dump would miss its type.
            InfinityMod.LOGGER.warn("[g03] the {} structure/piece types are not in BuiltInRegistries; "
                    + "registering the structure instance anyway", STRUCTURE_ID);
        }
        Optional<Holder.Reference<Structure>> present = structures.get(STRUCTURE_KEY);
        if (present.isPresent()) {
            return present.get();
        }
        ShipStructure structure = new ShipStructure(new Structure.StructureSettings(biomes));
        Holder.Reference<Structure> holder = RegistryBridge.register(structures, STRUCTURE_KEY, structure);
        InfinityMod.LOGGER.info("[g03] registered runtime structure {} ({} biome(s))",
                STRUCTURE_KEY.identifier(), biomes.size());
        return holder;
    }
}
