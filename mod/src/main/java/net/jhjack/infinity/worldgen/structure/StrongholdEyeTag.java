package net.jhjack.infinity.worldgen.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.registry.RegistryBridge;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Adds the port's {@code infinity:gen_<biomeId>_stronghold} wrappers to
 * {@code #minecraft:eye_of_ender_located}, so <b>eyes of ender can find them</b>.
 *
 * <h2>Why this is needed</h2>
 * {@code EnderEyeItem.use} does not search "the stronghold structure"; it searches the structure tag
 * {@link StructureTags#EYE_OF_ENDER_LOCATED} (javap: {@code EnderEyeItem.use} →
 * {@code ServerLevel.findNearestMapStructure(TagKey, BlockPos, int, boolean)}), and 26.3 ships that
 * tag with exactly one entry ({@code data/minecraft/tags/worldgen/structure/eye_of_ender_located.json}:
 * {@code "minecraft:stronghold"}). A generated biome never contains the vanilla structure (the
 * vanilla {@code strongholds} set is gated by {@code #minecraft:has_structure/stronghold} =
 * {@code #minecraft:is_overworld}), so without this injection the eye would return
 * {@code null} in every random dimension (the item then returns {@code InteractionResult.CONSUME}
 * without throwing) and the only way to find a stronghold would be {@code /locate}.
 *
 * <h2>How the tag is extended at runtime</h2>
 * The structure registry is a frozen {@link MappedRegistry}, and 26.3 has no public "add to tag"
 * API. {@code MappedRegistry.bindTags(Map)} is public and rebinds a tag through
 * {@code getOrCreateTagForRegistration(tag).bind(list)}; {@code HolderSet.Named.bind} only assigns
 * {@code contents} (javap: {@code putfield contents}), so rebinding an already-bound tag is legal.
 * After that, {@link RegistryBridge#refreeze(Registry)} resets {@code allTags} and calls
 * {@code freeze()}, which rebuilds {@code allTags} from {@code frozenTags} and runs
 * {@code refreshTagsInHolders()} — so both the registry-level lookup used by
 * {@code ServerLevel.findNearestMapStructure} and the per-holder {@code Holder.is(TagKey)} view see
 * the new entry. The whole sequence is the same unfreeze/refreeze dance
 * {@link RegistryBridge#register} already performs (and needs) on this registry.
 *
 * <h2>Limits</h2>
 * <ul>
 *   <li>Best effort: any failure is logged and swallowed. The stronghold still generates, it is then
 *       only findable with {@code /locate structure infinity:gen_<id>_stronghold}.</li>
 *   <li>A {@code /reload} rebuilds the structure tags from the data pack and drops the injected
 *       entries; they are re-added the next time a biome's stronghold wrapper is registered, i.e. on
 *       the next world load. This is documented in {@code docs/research/32-structure-coverage.md}.</li>
 *   <li>The registry is briefly unfrozen and re-frozen. That window already exists for every wrapper
 *       registration ({@link RegistryBridge#register} does the same on the same registry), and the
 *       only thing that is transiently empty is {@code allTags} — a tag lookup during the window
 *       returns {@code Optional.empty()} instead of throwing.</li>
 *   <li>The tag is global, but a level only ever queries the placements it knows
 *       ({@code ChunkGenerator#findNearestMapStructure} →
 *       {@code ChunkGeneratorStructureState#getPlacementsForStructure}), and a wrapper set is only in
 *       that list for dimensions whose biomes contain it. Wrappers of other dimensions are therefore
 *       invisible to the search.</li>
 * </ul>
 */
public final class StrongholdEyeTag {

    private StrongholdEyeTag() {}

    /**
     * Adds {@code wrapper} to {@code #minecraft:eye_of_ender_located} if it is not there yet.
     *
     * @return {@code true} when the tag contains the wrapper afterwards
     */
    public static boolean add(Registry<Structure> structures, Holder.Reference<Structure> wrapper) {
        if (!(structures instanceof MappedRegistry<Structure> mapped)) {
            InfinityMod.LOGGER.warn("[structure] {} is not a MappedRegistry; eyes of ender cannot "
                    + "target {}", describe(structures), wrapper.key().identifier());
            return false;
        }

        List<Holder<Structure>> merged = new ArrayList<>();
        for (Holder<Structure> holder : structures.getTagOrEmpty(StructureTags.EYE_OF_ENDER_LOCATED)) {
            merged.add(holder);
        }
        boolean already = merged.stream().anyMatch(holder -> holder.value() == wrapper.value());
        if (already) {
            return true;
        }
        merged.add(wrapper);

        try {
            RegistryBridge.unfreeze(structures);
            try {
                mapped.bindTags(Map.of(StructureTags.EYE_OF_ENDER_LOCATED, merged));
            } finally {
                // freeze() rebuilds MappedRegistry.allTags from frozenTags and refreshes the tags on
                // every Holder.Reference; skipping it would leave the registry unfrozen.
                RegistryBridge.refreeze(structures);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[structure] could not add {} to #minecraft:eye_of_ender_located; "
                    + "eyes of ender will not lead to it (/locate structure {} still works)",
                    wrapper.key().identifier(), wrapper.key().identifier(), t);
            return false;
        }

        boolean present = false;
        for (Holder<Structure> holder : structures.getTagOrEmpty(StructureTags.EYE_OF_ENDER_LOCATED)) {
            if (holder.value() == wrapper.value()) {
                present = true;
                break;
            }
        }
        if (present) {
            InfinityMod.LOGGER.info("[structure] #minecraft:eye_of_ender_located now contains {} "
                    + "({} entries); eyes of ender can locate it", wrapper.key().identifier(), merged.size());
        } else {
            InfinityMod.LOGGER.warn("[structure] {} was not added to #minecraft:eye_of_ender_located",
                    wrapper.key().identifier());
        }
        return present;
    }

    private static String describe(Registry<?> registry) {
        return registry == null ? "null registry" : registry.key().identifier().toString();
    }
}
