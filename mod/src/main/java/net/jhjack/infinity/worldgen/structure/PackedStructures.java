package net.jhjack.infinity.worldgen.structure;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.registry.RegistryBridge;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

/**
 * Registration of the M40 packed-void structures/sets, and the per-dimension structure-set filters
 * (owner: packed-dev).
 *
 * <h2>Keys</h2>
 *
 * <p>One packed dimension registers exactly <b>two</b> dynamic registry entries:
 *
 * <pre>
 * infinity:packed_&lt;dimId&gt;_&lt;path&gt;       Structure  (a {@link PackedStructure} wrapper)
 * infinity:packed_&lt;dimId&gt;_&lt;path&gt;_set   StructureSet (one entry, the high-density lattice)
 * </pre>
 *
 * <p>The key contains the dimension id so the same world reloads the same keys (the chunk NBT
 * references them) and so two packed dimensions never share an instance: the dimension gate can then
 * be a constant compare. Registration is idempotent (adopt an already registered pair instead of
 * overwriting it, exactly like {@code GeneratedStructureRegistry#ensureOne}).
 *
 * <h2>When it runs</h2>
 *
 * <p>{@code DimensionManager#build} calls {@link #ensure} <b>before</b> the {@code ServerLevel} is
 * constructed, i.e. before {@code ChunkGenerator#createState} runs and certainly before any chunk of
 * the dimension can be read. That is what makes a reload able to resolve the start keys of old
 * chunks (the {@code Unknown stucture id} error only exists when the key is missing).
 *
 * <h2>Structure-set filters (second, cheap gate)</h2>
 *
 * <p>Every level sees the whole {@code STRUCTURE_SET} registry in {@code ChunkGenerator#createState}.
 * The filters keep the packed mechanism invisible to the rest of the world:
 *
 * <ul>
 *   <li>{@link #withoutPacked} removes {@code infinity:packed_*} from a normal dimension. It returns
 *       the <b>original</b> lookup unchanged when no packed set was ever registered (the default
 *       configuration, so there is no cost and not even an extra object);</li>
 *   <li>{@link #onlyOwnPacked} leaves a packed dimension with <b>only</b> its own set, so vanilla
 *       structure sets and the per-biome wrappers can never generate there (a packed dimension has
 *       exactly one structure type by design).</li>
 * </ul>
 *
 * <p>Both are wrapped in {@link HolderLookup.RegistryLookup.Delegate} (the same pattern
 * {@code InfinityStructureSelection} uses) so tags/keys/lifecycle keep delegating.
 *
 * <h2>Growth cap</h2>
 *
 * <p>Each registration unfreezes/refreezes the structure registries ({@link RegistryBridge}), so the
 * number of packed dimensions is capped by {@code packed.maxDimensions} (default 64). Beyond the
 * cap the dimension degrades to a pure void with a WARN instead of growing the registries unbounded.
 */
public final class PackedStructures {

    /** "No dimension id" sentinel; same value as {@code DimensionManager.NO_ID}. */
    public static final int NO_DIMENSION = PackedMath.NO_DIMENSION;

    /** Key path prefix of every packed registry entry. */
    public static final String PREFIX = "packed_";

    /** The vanilla structure path of the stronghold wrapper (it needs the eye-of-ender tag). */
    private static final String STRONGHOLD_PATH = "stronghold";

    /** {@code dimId -> registered set holder}; presence also means "already ensured". */
    private static final Map<Integer, Holder.Reference<StructureSet>> SETS = new ConcurrentHashMap<>();

    /** Delegate ids that are missing from the registry; logged once each. */
    private static final java.util.Set<String> MISSING_DELEGATES =
            ConcurrentHashMap.newKeySet();

    private PackedStructures() {}

    // ---------------------------------------------------------------------------------------
    // Keys / paths
    // ---------------------------------------------------------------------------------------

    /** The path segment of a structure id (namespace stripped, made legal for a registry key). */
    public static String structurePath(String structureId) {
        if (structureId == null || structureId.isBlank()) {
            return "";
        }
        String trimmed = structureId.strip();
        int colon = trimmed.indexOf(':');
        String path = colon >= 0 ? trimmed.substring(colon + 1) : trimmed;
        StringBuilder safe = new StringBuilder(path.length());
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            boolean legal = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.' || c == '/';
            safe.append(legal ? c : '_');
        }
        return safe.toString();
    }

    /** {@code infinity:packed_<dimId>_<path>}. */
    public static ResourceKey<Structure> wrapperKey(int dimensionId, String structurePath) {
        return ResourceKey.create(Registries.STRUCTURE,
                InfinityMod.id(PREFIX + dimensionId + "_" + structurePath));
    }

    /** {@code infinity:packed_<dimId>_<path>_set}. */
    public static ResourceKey<StructureSet> setKey(int dimensionId, String structurePath) {
        return ResourceKey.create(Registries.STRUCTURE_SET,
                InfinityMod.id(PREFIX + dimensionId + "_" + structurePath + "_set"));
    }

    /** True for an {@code infinity:packed_*} registry path (structure or set). */
    public static boolean isPackedPath(String path) {
        return path != null && path.startsWith(PREFIX);
    }

    /** True for an {@code infinity:packed_*_set} structure-set key. */
    public static boolean isPackedSetKey(ResourceKey<StructureSet> key) {
        return key != null && InfinityMod.MOD_ID.equals(key.identifier().getNamespace())
                && isPackedPath(key.identifier().getPath());
    }

    /** The set registered for {@code dimensionId} this server session, or {@code null}. */
    public static Holder.Reference<StructureSet> registered(int dimensionId) {
        return SETS.get(dimensionId);
    }

    /**
     * Effective {@code stripHeavy} setting for one packed dimension, falling back to the global
     * {@link PackedTuning#stripHeavy()} if the structure set cannot be inspected.
     */
    public static boolean isStripHeavyEnabled(int dimensionId) {
        if (dimensionId == NO_DIMENSION) {
            return false;
        }
        Holder.Reference<StructureSet> set = SETS.get(dimensionId);
        if (set != null && set.isBound()) {
            for (StructureSet.StructureSelectionEntry entry : set.value().structures()) {
                if (entry.structure().isBound()
                        && entry.structure().value() instanceof PackedStructure packed) {
                    return packed.params().stripHeavy();
                }
            }
        }
        return PackedTuning.stripHeavy();
    }

    /** Drops the per-session cache (called from {@code DimensionManager#shutdown}). */
    public static void clear() {
        SETS.clear();
    }

    // ---------------------------------------------------------------------------------------
    // Registration
    // ---------------------------------------------------------------------------------------

    /**
     * Registers (once) the packed structure and its one-entry set of a dimension.
     *
     * <p>Fail-closed: a missing delegate, an empty/unknown pool id, a registration exception or the
     * {@code packed.maxDimensions} cap all log once and return {@code null}, which makes the
     * dimension a pure void instead of breaking level creation.
     *
     * @param server      the live server (its dynamic STRUCTURE/STRUCTURE_SET registries are used)
     * @param dimensionId the dimension's {@code DimensionSpec#id()}
     * @param structureId the persisted {@code packedStructureId} ({@code ""} = none)
     * @param biomeSet    the dimension's {@code BiomeSource#possibleBiomes()} as a direct holder set
     * @return the registered set holder, or {@code null} when the dimension degrades to a void
     */
    public static Holder.Reference<StructureSet> ensure(MinecraftServer server, int dimensionId,
                                                        String structureId,
                                                        HolderSet<Biome> biomeSet) {
        if (server == null || dimensionId == NO_DIMENSION || structureId == null
                || structureId.isBlank()) {
            return null;
        }
        try {
            Holder.Reference<StructureSet> known = SETS.get(dimensionId);
            if (known != null && known.isBound()) {
                return known;
            }
            Registry<Structure> structures = server.registryAccess().lookupOrThrow(Registries.STRUCTURE);
            Registry<StructureSet> structureSets =
                    server.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
            String path = structurePath(structureId);
            if (path.isEmpty()) {
                InfinityMod.LOGGER.warn("[packed] dim_{}: '{}' is not a usable structure id; the"
                        + " dimension stays a pure void", dimensionId, structureId);
                return null;
            }
            Identifier delegateId = Identifier.parse(structureId.strip());
            Holder.Reference<Structure> delegate = structures
                    .get(ResourceKey.create(Registries.STRUCTURE, delegateId)).orElse(null);
            if (delegate == null) {
                if (MISSING_DELEGATES.add(structureId)) {
                    InfinityMod.LOGGER.warn("[packed] structure {} is missing from the registry;"
                            + " a packed dimension that selected it stays a pure void", delegateId);
                }
                return null;
            }

            ResourceKey<Structure> wrapperKey = wrapperKey(dimensionId, path);
            ResourceKey<StructureSet> setKey = setKey(dimensionId, path);
            boolean wrapperPresent = structures.containsKey(wrapperKey);
            if (!wrapperPresent && SETS.size() >= PackedTuning.maxDimensions()) {
                InfinityMod.LOGGER.warn("[packed] dim_{}: packed.maxDimensions={} reached; the"
                        + " dimension stays a pure void (raise the key to register more packed"
                        + " dimensions)", dimensionId, PackedTuning.maxDimensions());
                return null;
            }
            Holder.Reference<Structure> wrapper;
            if (wrapperPresent) {
                wrapper = structures.getOrThrow(wrapperKey);
            } else {
                PackedStructure structure = new PackedStructure(delegate, biomeSet, dimensionId,
                        structureId, PackedTuning.copies(), PackedTuning.maxCopies(),
                        PackedTuning.overlap(), PackedTuning.heightMargin(),
                        PackedTuning.maxPieces(), PackedTuning.salt());
                wrapper = RegistryBridge.register(structures, wrapperKey, structure);
            }

            Holder.Reference<StructureSet> set;
            if (structureSets.containsKey(setKey)) {
                set = structureSets.getOrThrow(setKey);
            } else {
                // M42-D: the lattice is per structure now (packed.<structure>.spacing); the params
                // resolver returns the global value for a structure without per-structure keys.
                PackedTesting.Params params = PackedTuning.paramsFor(structureId);
                StructurePlacement placement = new RandomSpreadStructurePlacement(
                        params.spacing(), params.separation(), RandomSpreadType.LINEAR,
                        PackedTuning.salt());
                set = RegistryBridge.register(structureSets, setKey, new StructureSet(wrapper, placement));
                InfinityMod.LOGGER.info("[packed] dim_{} placement spacing={}/{} for {}",
                        dimensionId, params.spacing(), params.separation(), path);
            }
            if (STRONGHOLD_PATH.equals(path)) {
                // EnderEyeItem searches the #minecraft:eye_of_ender_located tag, not the structure
                // type; a generated-dimension stronghold is otherwise unfindable by the item.
                StrongholdEyeTag.add(structures, wrapper);
            }
            SETS.put(dimensionId, set);
            InfinityMod.LOGGER.info("[packed] dim_{} structure={} ({}) + set {} biomeSet={} {}"
                    + " params={}", dimensionId, structureId, path, setKey.identifier(),
                    biomeSet == null ? 0 : biomeSet.size(), PackedTuning.describe(),
                    PackedTuning.paramsFor(structureId).describe());
            return set;
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[packed] dim_{}: could not register the packed structure"
                    + " ('{}'); the dimension stays a pure void", dimensionId, structureId, t);
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Structure-set filters
    // ---------------------------------------------------------------------------------------

    /** The unfiltered lookup itself when no packed set is registered (the default configuration). */
    private static boolean hasPackedSet(HolderLookup.RegistryLookup<StructureSet> lookup) {
        return lookup.listElements().anyMatch(holder -> isPackedSetKey(holder.key()));
    }

    /**
     * A lookup with every {@code infinity:packed_*} set removed (a normal random dimension).
     *
     * <p>Returns the argument itself when nothing packed is registered, so the default configuration
     * pays neither an object nor a scan: {@code hasPackedSet} only runs when a packed dimension
     * exists in this server session.
     */
    public static HolderLookup<StructureSet> withoutPacked(HolderLookup<StructureSet> all) {
        if (!(all instanceof HolderLookup.RegistryLookup<StructureSet> lookup)
                || !hasPackedSet(lookup)) {
            return all;
        }
        return new HolderLookup.RegistryLookup.Delegate<StructureSet>() {
            @Override
            public HolderLookup.RegistryLookup<StructureSet> parent() {
                return lookup;
            }

            @Override
            public Optional<Holder.Reference<StructureSet>> get(ResourceKey<StructureSet> id) {
                return isPackedSetKey(id) ? Optional.empty() : lookup.get(id);
            }

            @Override
            public Stream<Holder.Reference<StructureSet>> listElements() {
                return lookup.listElements().filter(holder -> !isPackedSetKey(holder.key()));
            }
        };
    }

    /**
     * A lookup that exposes <b>only</b> this dimension's packed set (a packed dimension).
     *
     * <p>Fail-closed: when the registration is missing this returns an <b>empty</b> lookup, i.e. the
     * dimension gets no structures at all instead of accidentally generating another dimension's
     * structures. The second defence (the structure instance's own dimension gate) stays in
     * {@link PackedStructure} regardless.
     */
    public static HolderLookup<StructureSet> onlyOwnPacked(HolderLookup<StructureSet> all,
                                                           int dimensionId) {
        if (!(all instanceof HolderLookup.RegistryLookup<StructureSet> lookup)) {
            // Cannot filter without a registry lookup; the instance gate still blocks generation, but
            // log it because the state-level isolation is missing for this (not expected) case.
            InfinityMod.LOGGER.warn("[packed] dim_{}: structure sets are not a RegistryLookup;"
                    + " only the structure-level gate protects this dimension", dimensionId);
            return all;
        }
        Holder.Reference<StructureSet> own = SETS.get(dimensionId);
        return new HolderLookup.RegistryLookup.Delegate<StructureSet>() {
            @Override
            public HolderLookup.RegistryLookup<StructureSet> parent() {
                return lookup;
            }

            @Override
            public Optional<Holder.Reference<StructureSet>> get(ResourceKey<StructureSet> id) {
                return own != null && own.key().equals(id) ? Optional.of(own) : Optional.empty();
            }

            @Override
            public Stream<Holder.Reference<StructureSet>> listElements() {
                return own == null ? Stream.empty() : Stream.of(own);
            }
        };
    }
}
