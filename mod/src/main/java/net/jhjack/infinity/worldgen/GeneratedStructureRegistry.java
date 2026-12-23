package net.jhjack.infinity.worldgen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.world.special.g03.ShipStructures;
import net.jhjack.infinity.worldgen.structure.BiomeWrapperStructure;
import net.jhjack.infinity.worldgen.structure.StrongholdEyeTag;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.jhjack.infinity.worldgen.structure.UndergroundSites;
import net.jhjack.infinity.worldgen.structure.LandmarkMode;
import net.jhjack.infinity.worldgen.structure.LandmarkProfiles;
import net.jhjack.infinity.worldgen.structure.RegionalLandmarks;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement.FrequencyReductionMethod;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

/**
 * Per-<b>biome</b> structures for the generated {@code _generated:<id>} biomes.
 *
 * <h2>Original model</h2>
 * Every generated biome independently picks 0–4 structure types
 * ({@link RandomStructureSelection#draw(int)}) and allows them <i>in that biome</i>, whatever the
 * structure's normal biome range is. Two biomes of the same dimension therefore see different
 * structures, and a structure can appear in a biome vanilla would never put it in.
 *
 * <h2>26.3 translation</h2>
 * For each (biome id × drawn structure type):
 *
 * <ol>
 *   <li>resolve the vanilla 26.3 structure ({@code minecraft:mineshaft}, …) from
 *       {@code Registries.STRUCTURE};</li>
 *   <li>register a {@link BiomeWrapperStructure} whose {@code biomes()} is exactly the generated
 *       biome, delegating generation to that vanilla structure — key
 *       {@code infinity:gen_<biomeId>_<structurePath>};</li>
 *   <li>register a {@link StructureSet} containing only that wrapper. The {@link StructurePlacement}
 *       is the port's explicit one for the types whose 1.16 rule — or whose biome-pinned vanilla
 *       placement — a vanilla 26.3 set cannot express ({@link #explicitSpread(int, String)}:
 *       mineshaft, buried treasure, fortress, nether fossil, ship and <b>stronghold</b>), and
 *       otherwise the placement of the vanilla set the delegate belongs to, so
 *       spacing/separation/salt/ring layout stay the ones the original used for that type — key
 *       {@code infinity:gen_<biomeId>_<structurePath>_set}.</li>
 * </ol>
 *
 * <p><b>M65 modern-only supplement.</b> On top of the 1.16 list a generated biome also gets 0–2
 * structures that 1.16 never had — {@code bastion_remnant}, a {@code ruined_portal_*} look,
 * {@code ancient_city}, {@code trail_ruins}, {@code trial_chambers} and an {@code abandoned_camp_*}
 * look — from {@link RandomStructureSelection#modernOnly(int)}. The supplement has its own
 * SplitMix64 stream and its own wrapper/set keys ({@code infinity:gen_<biomeId>_<variant>}), so the
 * pre-M65 16-type draw, its golden vectors and every saved chunk are untouched. All six are already
 * members of a vanilla 26.3 {@code structure_set}, so their placement is copied from it.
 *
 * <h2>Stronghold: why the vanilla placement had to go</h2>
 * 26.3's {@code strongholds} set is a {@code ConcentricRingsStructurePlacement(count 128, distance 32,
 * spread 3)} whose {@code preferred_biomes} is {@code #minecraft:stronghold_biased_to}. Ring positions
 * are computed by {@code ChunkGeneratorStructureState#generateRingPositions}, which searches 112
 * blocks around each nominal ring point for a biome in {@code preferred_biomes}
 * ({@code BiomeSource#findBiomeHorizontal}) and — when the search finds nothing — falls back to the
 * nominal point ({@code lambda$generateRingPositions$0}: {@code new ChunkPos(x, z)}). Generated biomes
 * are not in that tag, so every ring point degenerates to the nominal one; whether a stronghold then
 * exists at all depends on those 128 fixed chunks happening to lie inside a biome that drew
 * {@code stronghold}, which is not something a world can rely on (and it is the one type the player
 * cannot complete the game without). The port therefore uses an explicit
 * {@link #STRONGHOLD_SPREAD random spread} instead: candidate chunks are spread over the whole
 * dimension and the wrapper's biome gate decides, so a drawn stronghold <i>always</i> generates.
 * The wrapper additionally joins {@code #minecraft:eye_of_ender_located} (see
 * {@code StrongholdEyeTag}) because {@code EnderEyeItem} searches that tag, not the structure type.
 *
 * <p>{@code ChunkGeneratorStructureState#createForNormal} then filters the whole
 * {@code STRUCTURE_SET} registry by "does any of its structures have one of the dimension's
 * biomes", which is exactly the per-biome gating 20w14 expresses through
 * {@code Biome#isValidStart}. No per-dimension filtering is needed any more, so
 * {@code InfinityChunkGenerator#createState} can hand the complete registry to vanilla.
 *
 * <h2>Cost and caching</h2>
 * The registry grows by at most {@code (4 + 2) × 2} entries per generated biome (legacy draw plus
 * the M65 modern supplement) and is cached per biome id (<b>not</b> per dimension), so two dimensions
 * sharing a biome id share its wrappers. Wrapper keys are derived from the biome id alone, which makes
 * the growth bounded by the number of distinct biome ids the player has visited.
 *
 * <h2>Save compatibility</h2>
 * Chunk NBT references structures by key, so a world saved with these wrappers reloads them only
 * after this class has re-registered the same keys — which happens deterministically when the level
 * is built (before any chunk of it is read). {@code -Dinfinity.structures=false} disables the whole
 * mechanism; existing worlds then keep their chunks but stop generating new wrapper structures.
 */
public final class GeneratedStructureRegistry {

    /** System property that turns the M4c wrapper structures off. */
    public static final String PROPERTY_ENABLED = "infinity.structures";

    /** Key path prefix inside the {@code infinity} namespace. */
    public static final String PREFIX = "gen_";

    /** Placement used when the delegate structure belongs to no vanilla structure set. */
    private static final int FALLBACK_SPACING = 32;
    private static final int FALLBACK_SEPARATION = 8;
    private static final int FALLBACK_SALT = 0x1F1E1D00;

    /**
     * The parameters of a random-spread placement as a pure value.
     *
     * <p>26.3's {@code StructurePlacement} static initialiser builds a codec against
     * {@code BuiltInRegistries}, which a plain-JVM unit test cannot initialise (the game is never
     * bootstrapped there; see {@code ShipStructures#isGameBootstrapped}). The overrides are therefore
     * defined as this record first and converted with {@link #toPlacement()} only when a wrapper is
     * registered. That also lets the density test assert the exact parameters without a game boot.
     *
     * <p>The spread type is always {@link RandomSpreadType#LINEAR}: all five overrides use the linear
     * offset draw, which is what 1.16 used for these structures.
     *
     * <p>{@link #toPlacement()} relies on this javap-verified constructor (26.3
     * {@code minecraft-merged.jar}), whose eight parameters are {@code locateOffset, reductionMethod,
     * frequency, salt, exclusionZone, spacing, separation, spreadType} in that order:
     * <pre>{@code
     * public RandomSpreadStructurePlacement(net.minecraft.core.Vec3i,
     *     net.minecraft.world.level.levelgen.structure.placement
     *         .AbstractSpreadingStructurePlacement$FrequencyReductionMethod,
     *     float, int, java.util.Optional<...ExclusionZone>, int, int,
     *     net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType);
     * public RandomSpreadStructurePlacement(int spacing, int separation, RandomSpreadType, int salt);
     * }</pre>
     * and on these enum constants (same javap run):
     * <pre>{@code
     * FrequencyReductionMethod.DEFAULT
     * FrequencyReductionMethod.LEGACY_TYPE_1
     * FrequencyReductionMethod.LEGACY_TYPE_2
     * FrequencyReductionMethod.LEGACY_TYPE_3
     * public boolean shouldGenerate(long, int, int, int, float);
     * }</pre>
     */
    record SpreadPlacement(int spacing, int separation, float frequency,
                           FrequencyReductionMethod frequencyReductionMethod,
                           int salt, Vec3i locateOffset) {

        /** The 26.3 placement with these parameters. */
        RandomSpreadStructurePlacement toPlacement() {
            return new RandomSpreadStructurePlacement(locateOffset, frequencyReductionMethod,
                    frequency, salt, Optional.empty(), spacing, separation, RandomSpreadType.LINEAR);
        }
    }

    /**
     * 1.16 {@code nether_fossil}: spacing 2 / separation 1 / salt 14357921
     * ({@code structure/NetherFossilFeature.java:25-47}), i.e. one fossil per 2×2 chunks (1/4).
     *
     * <p>26.3's own {@code data/minecraft/worldgen/structure_set/nether_fossils.json} has exactly the
     * same parameters (verified from {@code minecraft-merged.jar}: {@code spacing 2},
     * {@code separation 1}, {@code salt 14357921}), so this override is a no-op against vanilla data.
     * It is still stated explicitly: the density is a 1.16 gameplay property, so it must not follow a
     * data pack that edits the vanilla set.
     */
    private static final SpreadPlacement NETHER_FOSSIL_SPREAD = new SpreadPlacement(
            2, 1, 1.0F, FrequencyReductionMethod.DEFAULT, 14357921, Vec3i.ZERO);

    /**
     * 1.16 {@code fortress} ({@code NetherFortressFeature.java:37-49}):
     *
     * <pre>
     * k = chunkX &gt;&gt; 4; l = chunkZ &gt;&gt; 4;          // 16×16-chunk region
     * random.setSeed(k ^ l &lt;&lt; 4 ^ seed);
     * random.nextInt();
     * if (random.nextInt(3) != 0) return false;    // 1/3 of the regions
     * return chunkX == (k &lt;&lt; 4) + 4 + random.nextInt(8)
     *     &amp;&amp; chunkZ == (l &lt;&lt; 4) + 4 + random.nextInt(8);  // one chunk in the inner 8×8
     * </pre>
     *
     * <p>So a fortress exists in one of the 8×8 eligible chunks of a region with p = 1/3:
     * <b>1/192 for an eligible chunk, 1/768 averaged over all 256 chunks of the region</b>. The
     * 1/192 figure is usually quoted "per chunk", but it is conditional on the chunk being in the
     * inner 8×8; a flat 1/192 per chunk would be four times denser than 1.16.
     *
     * <p>spacing 16 / separation 8 reproduces the region grid and restricts the candidate chunk to an
     * 8×8 block, and {@link FrequencyReductionMethod#LEGACY_TYPE_1} is exactly this reducer: it
     * re-derives the region from the candidate chunk ({@code chunkX >> 4}), seeds
     * {@code regionX ^ regionZ << 4 ^ seed}, discards one {@code nextInt()} and requires
     * {@code nextInt(3) == 0}. The salt is ignored by that reducer, so {@code 0} mirrors the original,
     * which had no salt. frequency 1/3 therefore restores the original 1/3 acceptance <i>of the same
     * regions</i> (the region RNG is bit-identical to 1.16's), while the 16×16 grid keeps the original
     * clumping. For comparison, the 26.3 {@code nether_complexes} 27/4 grid without the bastion gives
     * 1/729 (≈5% denser than the 1/768 average, but it has no 1/3 acceptance and no 1/192
     * eligible-chunk rate), and spacing 1 + frequency 1/192 (LEGACY_TYPE_3) would be the 4×-too-dense
     * reading of 1/192.
     *
     * <p>The one approximation: 26.3 puts the candidate at offset 0..7 inside the region, while 1.16
     * used 4..11 — the same 8×8 shape, shifted 4 chunks.
     */
    private static final SpreadPlacement FORTRESS_SPREAD = new SpreadPlacement(
            16, 8, 1.0F / 3.0F, FrequencyReductionMethod.LEGACY_TYPE_1, 0, Vec3i.ZERO);

    /**
     * 20w14's {@code ship} ({@code G03.java:138-139}) starts in every chunk with
     * {@code (x &amp; 1) == 0 &amp;&amp; (z &amp; 1) == 0}: exactly one start per 2×2 chunk region, i.e. 1/4 of
     * all chunks (three ships each). {@code spacing 2 / separation 1} makes
     * {@code nextInt(spacing - separation)} = {@code nextInt(1)} = 0, so the candidate of every 2×2
     * region <b>is</b> its even/even chunk; frequency 1.0 keeps every candidate. {@code ShipStructure}'s
     * own {@code ShipGrid.isStructureChunk} gate is then satisfied on every candidate (it cannot
     * reduce the density any more) and is kept as a second line of defence.
     *
     * <p>Before this, spacing 2 / separation 0 picked a random chunk of each 2×2 region and the
     * structure-side even/even gate rejected 3 of 4 candidates: 1/16 of all chunks instead of 1/4.
     */
    private static final SpreadPlacement SHIP_SPREAD = new SpreadPlacement(
            2, 1, 1.0F, FrequencyReductionMethod.DEFAULT, 0x5A17, Vec3i.ZERO);

    /** The 26.3 id of the one type whose vanilla <i>placement</i> cannot work in a generated biome. */
    public static final String STRONGHOLD_MODERN_ID = "stronghold";

    /** One stronghold candidate per 32×32 chunks (the scale every vanilla non-ring set uses). */
    private static final int STRONGHOLD_SPACING = 32;
    /** Candidates sit in the inner 24×24 chunks of a region, so two strongholds are ≥ 8 chunks apart. */
    private static final int STRONGHOLD_SEPARATION = 8;

    /**
     * Salt of the stronghold spread: {@code 0x5354524F} = {@code "STRO"} in ASCII. Any value works as
     * long as it is distinct from every vanilla set's salt (0, 10387312, 10387313, 10387319, 10387320,
     * 14357617…14357621, 14357921, 165745295, 165745296), because the salt selects the candidate
     * lattice: sharing a salt with, say, {@code ocean_monuments} would make the two structures
     * compete for the same chunks.
     */
    private static final int STRONGHOLD_SALT = 0x5354524F;

    /**
     * The port's placement for {@code stronghold}: a plain random spread,
     * <b>one candidate per 32×32 chunks (1/1024 of all chunks), salt {@code 0x5354524F}</b>.
     *
     * <h2>Why not the vanilla ring placement</h2>
     * 26.3's {@code strongholds} set is
     * {@code ConcentricRingsStructurePlacement(count 128, distance 32, spread 3)} with
     * {@code preferred_biomes = #minecraft:stronghold_biased_to}. {@code ChunkGeneratorStructureState}
     * computes its ring positions by searching 112 blocks around each nominal ring point for a biome
     * in {@code preferred_biomes} ({@code BiomeSource#findBiomeHorizontal}); a generated biome is not
     * in the tag, so every search returns {@code null} and the position falls back to the nominal
     * ring point (javap: {@code lambda$generateRingPositions$0} returns
     * {@code new ChunkPos(x, z)} when the search is null). Strongholds would then only exist if one of
     * those 128 fixed chunks happened to lie inside a biome that drew stronghold — possibly zero,
     * which makes the game uncompletable. A random spread has no biome preference at all: the
     * wrapper's {@code biomes()} is the only gate, so <b>every</b> drawn stronghold biome gets
     * strongholds, spread over the whole dimension.
     *
     * <h2>Density</h2>
     * <ul>
     *   <li>Candidates: {@code 1/(32×32)} = <b>1/1024 chunks</b> (0.098 %), i.e. one per 512×512
     *       blocks.</li>
     *   <li>All stronghold wrappers use the same parameters, so the candidate lattice is shared: a
     *       candidate chunk belongs to exactly one biome, and only that biome's wrapper (if it drew
     *       stronghold) can generate there. Effective density in a dimension is therefore ≈ 1/1024
     *       chunks × (fraction of the dimension covered by stronghold-drawing biomes), never
     *       1/1024 <i>per biome</i>.</li>
     *   <li>For comparison: vanilla 26.3 places 128 strongholds on concentric rings whose first ring
     *       is ≈2048 blocks out (the ring count per ring grows and the outermost ring is ≈1000 chunks
     *       out, so the ring band averages roughly one stronghold per 30 000 chunks). This override
     *       is intentionally much denser, because a random dimension can be small, the stronghold is
     *       the only way to reach the End, and the port's own mineshafts already allow 1/4 chunks when
     *       drawn. It is still ≈250× sparser than a drawn mineshaft.</li>
     *   <li>Separation 8 chunks = 128 blocks between neighbouring starts, which is wider than the
     *       stronghold's footprint (±3 chunks around the start).</li>
     * </ul>
     *
     * <p>Independent of the biome id: every stronghold wrapper of every dimension uses this exact
     * record, so the candidate lattice is identical everywhere and biome-independent.
     */
    private static final SpreadPlacement STRONGHOLD_SPREAD = new SpreadPlacement(
            STRONGHOLD_SPACING, STRONGHOLD_SEPARATION, 1.0F,
            FrequencyReductionMethod.DEFAULT, STRONGHOLD_SALT, Vec3i.ZERO);

    private final Registry<Structure> structures;
    private final Registry<StructureSet> structureSets;

    /** {@code biomeId -> the wrapper sets registered for it}; presence also means "already ensured". */
    private final Map<Integer, List<Holder.Reference<StructureSet>>> setsByBiome = new LinkedHashMap<>();

    /** {@code delegate structure -> placement of the vanilla set it belongs to} (built lazily). */
    private final Map<Structure, StructurePlacement> placementsByDelegate = new LinkedHashMap<>();

    /** Vanilla structure ids this 26.3 version does not have; logged once each. */
    private final Set<String> missingDelegates = new LinkedHashSet<>();
    private final List<UndergroundLandmark> underground = new ArrayList<>();
    private int biomeCount = -1;

    /**
     * In the all pool each vanilla type has three serializable placements shared across dimensions.
     * Legacy keeps the original underground grid. Publish snapshots before a new generator starts.
     */
    public void ensureUnderground(Registry<Biome> biomes) {
        if (biomeCount == biomes.size() || !enabled()) return;
        HolderSet<Biome> eligible = HolderSet.direct(biomes.listElements().toList());
        if (biomeCount < 0) {
            var entries = new ArrayList<StructureSet.StructureSelectionEntry>();
            boolean regional = InfinityConfig.structurePoolAll();
            // A stored start is deserialized by structure key, independently of whether
            // the grid is still enabled. Bind all structures first and all placements second.
            var additions = new LinkedHashMap<ResourceKey<Structure>, Structure>();
            var variants = new LinkedHashMap<ResourceKey<Structure>, ResourceKey<StructureSet>>();
            for (String name : LandmarkProfiles.TYPES) {
                var delegate = structures.get(ResourceKey.create(Registries.STRUCTURE, Identifier.parse(name)));
                if (delegate.isEmpty()) continue;
                for (var mode : LandmarkMode.values()) {
                    String path = RegionalLandmarks.setName(name, mode, false);
                    var key = ResourceKey.create(Registries.STRUCTURE, InfinityMod.id(
                            mode == LandmarkMode.UNDERGROUND ? "underground_" + name : path));
                    variants.put(key, ResourceKey.create(Registries.STRUCTURE_SET, InfinityMod.id(path)));
                    if (!structures.containsKey(key)) {
                        additions.put(key, new UndergroundLandmark(delegate.get(), eligible, mode, false));
                    }
                    if (LandmarkProfiles.denseVariant(name, mode)) {
                        var denseId = InfinityMod.id(RegionalLandmarks.setName(name, mode, true));
                        var denseKey = ResourceKey.create(Registries.STRUCTURE, denseId);
                        variants.put(denseKey, ResourceKey.create(Registries.STRUCTURE_SET, denseId));
                        if (!structures.containsKey(denseKey)) {
                            additions.put(denseKey, new UndergroundLandmark(delegate.get(), eligible, mode, true));
                        }
                    }
                }
            }
            RegistryBridge.registerBatch(structures, additions);
            var grids = new LinkedHashMap<ResourceKey<StructureSet>, StructureSet>();
            for (var variant : variants.entrySet()) {
                var wrapper = structures.getOrThrow(variant.getKey());
                if (!(wrapper.value() instanceof UndergroundLandmark landmark)) continue;
                underground.add(landmark);
                String name = landmark.typeName();
                if (!regional) {
                    if (landmark.mode() == LandmarkMode.UNDERGROUND && UndergroundSites.TYPES.contains(name)) {
                        entries.add(StructureSet.entry(wrapper));
                    }
                    continue;
                }
                var id = variant.getValue();
                if (structureSets.containsKey(id)) continue;
                int spacing = landmark.dense() ? LandmarkProfiles.denseSpacing(name) : LandmarkProfiles.spacing(name);
                int separation = landmark.dense() ? spacing - 1 : LandmarkProfiles.separation(name);
                var spread = new RandomSpreadStructurePlacement(spacing, separation,
                        RandomSpreadType.LINEAR, LandmarkProfiles.salt(name));
                grids.put(id, new StructureSet(List.of(StructureSet.entry(wrapper)), spread));
                if (STRONGHOLD_MODERN_ID.equals(name)) StrongholdEyeTag.add(structures, wrapper);
            }
            RegistryBridge.registerBatch(structureSets, grids);
            var group = ResourceKey.create(Registries.STRUCTURE_SET, InfinityMod.id("underground_landmarks"));
            if (!entries.isEmpty() && !structureSets.containsKey(group)) {
                var placement = new SpreadPlacement(UndergroundSites.SPACING, UndergroundSites.SEPARATION,
                        1.0F, FrequencyReductionMethod.DEFAULT, UndergroundSites.SALT, Vec3i.ZERO);
                RegistryBridge.register(structureSets, group, new StructureSet(List.copyOf(entries), placement.toPlacement()));
            }
            InfinityMod.LOGGER.info("[structure] registered {} landmark variants, regional={}", underground.size(), regional);
        }
        for (var structure : underground) structure.updateBiomes(eligible);
        biomeCount = biomes.size();
    }

    public GeneratedStructureRegistry(Registry<Structure> structures, Registry<StructureSet> structureSets) {
        this.structures = structures;
        this.structureSets = structureSets;
    }

    /** The registries of the running server. */
    public static GeneratedStructureRegistry forServer(net.minecraft.server.MinecraftServer server) {
        return new GeneratedStructureRegistry(
                server.registryAccess().lookupOrThrow(Registries.STRUCTURE),
                server.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET));
    }

    /** Whether M4c wrapper structures are enabled ({@code -Dinfinity.structures}, default on). */
    public static boolean enabled() {
        return !"false".equalsIgnoreCase(System.getProperty(PROPERTY_ENABLED, "true"));
    }

    /** {@code infinity:gen_<biomeId>_<structurePath>}. */
    public static ResourceKey<Structure> wrapperKey(int oldId, String structurePath) {
        return ResourceKey.create(Registries.STRUCTURE,
                InfinityMod.id(PREFIX + oldId + "_" + structurePath));
    }

    /** {@code infinity:gen_<biomeId>_<structurePath>_set}. */
    public static ResourceKey<StructureSet> setKey(int oldId, String structurePath) {
        return ResourceKey.create(Registries.STRUCTURE_SET,
                InfinityMod.id(PREFIX + oldId + "_" + structurePath + "_set"));
    }

    /** The sets registered for {@code oldId}, or an empty list when nothing was drawn. */
    public List<Holder.Reference<StructureSet>> lookup(int oldId) {
        List<Holder.Reference<StructureSet>> sets = setsByBiome.get(oldId);
        return sets == null ? List.of() : sets;
    }

    /** Ids this registry has already processed (diagnostics / {@code /infinity info}). */
    public Set<Integer> ensuredBiomes() {
        return Set.copyOf(setsByBiome.keySet());
    }

    /**
     * The structure ids a generated biome gets for the configured pool (M36.3).
     *
     * <p>{@code allStructures=true} is the default {@code structurePool=all}: one unified 0–6 draw
     * over every 26.3 structure (plus the port's {@code infinity:ship}). {@code false} is
     * {@code structurePool=legacy}: the faithful 20w14/1.16 draw (0–4 types, same as pre-M65).
     *
     * <p>Pure: this is the part a unit test can pin without a registry, and the part that must agree
     * between the two sides of a connection.
     */
    public static List<String> structureIds(int oldId, boolean allStructures) {
        return RandomStructureSelection.structuresFor(oldId, allStructures);
    }

    /**
     * The unified all-structure list (legacy-compatible method name).
     *
     * @deprecated use {@link #structureIds(int, boolean)}; kept for diagnostics and older tests.
     */
    @Deprecated
    public static List<String> modernStructureIds(int oldId) {
        return structureIds(oldId, true);
    }

    /**
     * The <b>1.16</b> structure ids of a biome (the faithful 20w14 list, 0–4 types).
     *
     * <p>This is what {@code structurePool=legacy} selects and what the golden vectors pin; the all
     * pool uses a separate stream and does not contain this prefix as a distinct phase.
     */
    public static List<String> legacyStructureIds(int oldId) {
        return RandomStructureSelection.legacyStructures(oldId);
    }

    /**
     * The port's own spread parameters for the types whose placement a vanilla 26.3
     * {@code StructureSet} cannot express — either because the 1.16 rule was not a random spread
     * (mineshaft, buried treasure, fortress) or because the vanilla placement is biome-pinned and a
     * generated biome can never satisfy it (stronghold) — or {@code null} when the delegate set's
     * placement should be copied (the default case, which keeps the 1:1 types exactly as 26.3 ships
     * them).
     *
     * <p>Pure and registry-free: the result depends only on {@code oldId} and {@code modern}, never on
     * a data pack, registration order or visit order. It also never changes the wrapper/set keys —
     * those stay {@link #wrapperKey(int, String)} / {@link #setKey(int, String)}.
     *
     * <p>Package-private so a unit test can pin the exact density without building a
     * {@code StructureSet} registry; {@link SpreadPlacement#toPlacement()} is what the game uses.
     */
    static SpreadPlacement explicitSpread(int oldId, String modern) {
        if (RandomStructureSelection.SHIP_MODERN_ID.equals(modern)) {
            return SHIP_SPREAD;
        }
        return switch (modern) {
            // 1.16 MineshaftFeature.java:26-31:
            //   setLargeFeatureSeed(seed, x, z); nextDouble() < p   (p = nextFloat()/2 per biome)
            // LEGACY_TYPE_3 is exactly that reducer (verified with javap: it uses
            // setLargeFeatureSeed and nextDouble; the salt is ignored by it).
            case "mineshaft" -> new SpreadPlacement(1, 0,
                    RandomStructureSelection.mineshaftProbability(oldId),
                    FrequencyReductionMethod.LEGACY_TYPE_3, 0, Vec3i.ZERO);
            // 1.16 BuriedTreasureFeature.java:25-33:
            //   setLargeFeatureWithSalt(seed, x, z, 10387320); nextFloat() < p   (p = nextFloat()/20)
            // LEGACY_TYPE_2 is exactly that reducer and hard-codes the 10387320 salt itself; the
            // placement's own salt only moves the (spacing 1) candidate chance, which is fixed.
            case "buried_treasure" -> new SpreadPlacement(1, 0,
                    RandomStructureSelection.buriedTreasureProbability(oldId),
                    FrequencyReductionMethod.LEGACY_TYPE_2, 10387320, new Vec3i(9, 0, 9));
            // 1.16 nether_fossil is already a plain 2/1 random spread (see NETHER_FOSSIL_SPREAD).
            case "nether_fossil" -> NETHER_FOSSIL_SPREAD;
            // 1.16 fortress is a per-region 1/3 check, not a flat probability (see FORTRESS_SPREAD).
            case "fortress" -> FORTRESS_SPREAD;
            // 26.3's ConcentricRingsStructurePlacement cannot reach a generated biome: its
            // preferred_biomes tag is #minecraft:stronghold_biased_to and the ring search falls back
            // to the nominal ring point when nothing matches. See STRONGHOLD_SPREAD.
            case STRONGHOLD_MODERN_ID -> STRONGHOLD_SPREAD;
            default -> null;
        };
    }

    /** Where the placement of a drawn type comes from — see {@link #placementSource(String)}. */
    enum PlacementSource {
        /** {@link #explicitSpread(int, String)} returns the port's own parameters. */
        EXPLICIT,
        /** {@link #placementFor(Holder)} copies the vanilla {@code StructureSet} that contains it. */
        VANILLA_SET,
        /** No placement source at all: the type would fall back to {@link #FALLBACK_SPACING}. */
        NONE
    }

    /**
     * The types whose placement is copied from the vanilla set that contains the delegate (the 1:1
     * cases and, since M65, the whole modern-only supplement). This is the documented audit table's
     * "copy" column; a drawn id must be either here or in the {@code explicitSpread} switch.
     */
    private static final Set<String> VANILLA_SET_PLACEMENT = vanillaSetPlacement();

    private static Set<String> vanillaSetPlacement() {
        Set<String> ids = new LinkedHashSet<>(Set.of(
                "pillager_outpost", "jungle_pyramid", "ocean_ruin_cold", "desert_pyramid", "igloo",
                "swamp_hut", "monument", "end_city", "mansion", "shipwreck", "village_plains"));
        // M65 modern supplement. Every one of these structures is already listed in a vanilla
        // data/minecraft/worldgen/structure_set/*.json, so copying that set's placement keeps the
        // spacing/separation/salt 26.3 ships for the type instead of inventing a density:
        //   nether_complexes (bastion_remnant), ruined_portals (six overworld looks),
        //   ancient_cities, trail_ruins, trial_chambers, abandoned_camp (the six port variants).
        ids.add("bastion_remnant");
        ids.addAll(RandomStructureSelection.RUINED_PORTAL_VARIANTS);
        ids.add("ancient_city");
        ids.add("trail_ruins");
        ids.add("trial_chambers");
        ids.addAll(RandomStructureSelection.ABANDONED_CAMP_VARIANTS);
        // M36.2: every 26.3 structure key is reachable. These are variants of the 1.16 types whose
        // base key the legacy draw already covers; each belongs to the same vanilla structure_set
        // (mineshafts / shipwrecks / ocean_ruins / villages / ruined_portals), so the placement is
        // copied rather than invented.
        ids.add("mineshaft_mesa");
        ids.add("shipwreck_beached");
        ids.add("ocean_ruin_warm");
        ids.add("village_desert");
        ids.add("village_savanna");
        ids.add("village_snowy");
        ids.add("village_taiga");
        ids.add("ruined_portal_nether");
        return Set.copyOf(ids);
    }

    /**
     * Where the placement of a drawn 26.3 structure id comes from.
     *
     * <p>Pure and registry-free (a unit test can assert that all 17 1.16 types are covered without a
     * game bootstrap), and the single place that answers "does this type have a placement at all".
     * {@code NONE} is never reached for a drawn type any more; it exists so the test can fail loudly
     * when a mapping is added without a placement.
     */
    static PlacementSource placementSource(String modern) {
        if (modern == null) {
            return PlacementSource.NONE;
        }
        // oldId 0 only: the explicit types' *shape* (spacing/separation/method) is biome-independent;
        // only the mineshaft/buried-treasure frequency depends on the id, and any id yields a record.
        if (explicitSpread(0, modern) != null) {
            return PlacementSource.EXPLICIT;
        }
        return VANILLA_SET_PLACEMENT.contains(modern) ? PlacementSource.VANILLA_SET : PlacementSource.NONE;
    }

    /** {@link #explicitSpread(int, String)} as the real 26.3 placement, or {@code null}. */
    private static StructurePlacement explicitPlacement(int oldId, String modern) {
        SpreadPlacement spread = explicitSpread(oldId, modern);
        return spread == null ? null : spread.toPlacement();
    }

    /**
     * The biome gate of a wrapper: exactly the one generated biome, as a direct holder set.
     *
     * <p>Pure (no game bootstrap; {@code HolderSet.direct} only copies the list) so
     * {@code StructureCoverageTest} can assert that the gate accepts that biome and no other, which
     * is the property the whole per-biome model rests on.
     */
    static HolderSet<Biome> biomeGate(Holder<Biome> biome) {
        return HolderSet.direct(List.of(biome));
    }

    /**
     * Registers (once) the wrapper structures and structure sets of one generated biome.
     *
     * @param oldId the 1.16 biome id — the seed of the draw
     * @param biome the generated biome holder the wrappers are restricted to
     * @return the wrapper structure sets, in draw order
     */
    public List<Holder.Reference<StructureSet>> ensure(int oldId, Holder<Biome> biome) {
        List<Holder.Reference<StructureSet>> cached = setsByBiome.get(oldId);
        if (cached != null) {
            return cached;
        }
        List<Holder.Reference<StructureSet>> created = new ArrayList<>();
        try {
            HolderSet<Biome> only = biomeGate(biome);
            boolean allStructures = InfinityConfig.structurePoolAll();
            List<String> names = structureIds(oldId, allStructures);
            for (String modern : names) {
                Holder.Reference<StructureSet> set =
                        ensureOne(oldId, modern, structurePath(modern), only);
                if (set != null) {
                    created.add(set);
                }
            }
            InfinityMod.LOGGER.info("[structure] biome {} ({}): {} of {} type(s) registered: {} "
                            + "(pool={})",
                    oldId, biome.unwrapKey().map(key -> key.identifier().toString()).orElse("?"),
                    created.size(), names.size(), names,
                    allStructures ? "all" : "legacy");
        } catch (Throwable t) {
            InfinityMod.LOGGER.error("[structure] could not register the structure wrappers of biome "
                    + oldId + "; the dimension keeps generating, just without them", t);
        }
        List<Holder.Reference<StructureSet>> result = List.copyOf(created);
        setsByBiome.put(oldId, result);
        return result;
    }

    /**
     * Registers one wrapper + its set, or adopts the already registered pair.
     *
     * @param modern the 26.3 structure id (a bare vanilla path such as {@code mineshaft}, or a full
     *               id such as {@code infinity:ship})
     * @param path   the id without its namespace, used for the wrapper/set key paths
     */
    private Holder.Reference<StructureSet> ensureOne(int oldId, String modern, String path,
                                                     HolderSet<Biome> only) {
        Holder.Reference<Structure> delegate;
        if (RandomStructureSelection.SHIP_MODERN_ID.equals(modern)) {
            // 20w14's 'ship' has no vanilla counterpart: the port's own structure is registered on
            // demand (see world/special/g03/ShipStructures) and then wrapped like any other type.
            try {
                delegate = ShipStructures.ensureRegistered(structures, only);
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[structure] could not register the port's ship structure; "
                        + "skipping it for biome " + oldId, t);
                return null;
            }
        } else {
            ResourceKey<Structure> delegateKey = ResourceKey.create(Registries.STRUCTURE,
                    Identifier.parse(modern));
            delegate = structures.get(delegateKey).orElse(null);
            if (delegate == null) {
                if (missingDelegates.add(modern)) {
                    InfinityMod.LOGGER.warn("[structure] 26.3 structure {} is missing from the registry; "
                            + "skipping it for every generated biome", delegateKey.identifier());
                }
                return null;
            }
        }

        StructurePlacement placement = explicitPlacement(oldId, modern);
        if (placement == null) {
            placement = placementFor(delegate);
        }
        if (placement == null) {
            placement = new RandomSpreadStructurePlacement(FALLBACK_SPACING, FALLBACK_SEPARATION,
                    RandomSpreadType.LINEAR, FALLBACK_SALT);
            InfinityMod.LOGGER.warn("[structure] no vanilla set contains {}; falling back to a "
                            + "spread placement ({} / {} / salt {})",
                    modern, FALLBACK_SPACING, FALLBACK_SEPARATION, FALLBACK_SALT);
        }

        ResourceKey<Structure> wrapperKey = wrapperKey(oldId, path);
        Holder.Reference<Structure> wrapper;
        boolean newWrapper = !structures.containsKey(wrapperKey);
        if (newWrapper) {
            BiomeWrapperStructure structure = new BiomeWrapperStructure(delegate, only);
            wrapper = RegistryBridge.register(structures, wrapperKey, structure);
        } else {
            wrapper = structures.getOrThrow(wrapperKey);
        }

        ResourceKey<StructureSet> setKey = setKey(oldId, path);
        Holder.Reference<StructureSet> set;
        boolean newSet = !structureSets.containsKey(setKey);
        if (newSet) {
            StructureSet structureSet = new StructureSet(List.of(StructureSet.entry(wrapper)), placement);
            set = RegistryBridge.register(structureSets, setKey, structureSet);
        } else {
            set = structureSets.getOrThrow(setKey);
        }

        InfinityMod.LOGGER.info(
                "[structure] {} -> wrapper {} (id={}) + set {} (id={}) placement={}",
                modern, wrapperKey.identifier(), structures.getId(wrapper.value()),
                setKey.identifier(), structureSets.getId(set.value()),
                describePlacement(placement));

        if (STRONGHOLD_MODERN_ID.equals(modern)) {
            // EnderEyeItem searches #minecraft:eye_of_ender_located, and that tag lists only
            // minecraft:stronghold (which never exists in a generated-biome dimension). Adding the
            // wrapper is what lets a survival player actually find the End portal room.
            StrongholdEyeTag.add(structures, wrapper);
        }
        return set;
    }

    /**
     * A one-line spread description for the registration log. The frequency/salt/reduction method are
     * protected in 26.3, so only the public spacing/separation/spread type can be shown; the
     * frequency-based overrides are described by their construction site instead.
     */
    private static String describePlacement(StructurePlacement placement) {
        if (placement instanceof RandomSpreadStructurePlacement spread) {
            return "RandomSpread[spacing=" + spread.spacing()
                    + ", separation=" + spread.separation()
                    + ", spread=" + spread.spreadType() + "]";
        }
        return placement.getClass().getSimpleName();
    }

    /**
     * The key path of a structure id: {@code mineshaft} stays {@code mineshaft}, {@code infinity:ship}
     * becomes {@code ship}. Keeps every existing wrapper key unchanged (they are part of the save
     * format) while allowing namespaced port structures.
     */
    private static String structurePath(String modern) {
        int colon = modern.indexOf(':');
        return colon < 0 ? modern : modern.substring(colon + 1);
    }

    /**
     * The placement of the vanilla set that contains {@code delegate}.
     *
     * <p>Copying it is what keeps 20w14's spacing/separation/salt for the type: the original draws a
     * type and then uses that type's own placement rule, never a fresh random one. The wrapper and the
     * vanilla set therefore share candidate chunks, but their biome gates are disjoint in a
     * generated-biome-only dimension, so only one of them can place there.
     *
     * <p>Only reached for types {@link #explicitSpread(int, String)} does not override.
     */
    private StructurePlacement placementFor(Holder<Structure> delegate) {
        Structure target = delegate.value();
        StructurePlacement cached = placementsByDelegate.get(target);
        if (cached != null) {
            return cached;
        }
        for (Map.Entry<ResourceKey<StructureSet>, StructureSet> entry : structureSets.entrySet()) {
            StructureSet set = entry.getValue();
            for (StructureSet.StructureSelectionEntry selection : set.structures()) {
                if (selection.structure().value() == target) {
                    placementsByDelegate.put(target, set.placement());
                    return set.placement();
                }
            }
        }
        return null;
    }
}
