package net.jhjack.infinity.worldgen;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Maps the 1.16 block names recorded in the golden vectors ({@code docs/research/10-block-pools-116.jsonl})
 * onto 26.3 {@link BlockState}s.
 *
 * <p>The vectors store <b>1.16 registry paths</b> ({@code warped_hyphae}, {@code magenta_glazed_terracotta},
 * ...), so a few renames have to be bridged; everything else is resolved straight through the block
 * registry. The aliases below were verified against the 26.3 registry (the old name is absent, the
 * new name is present); names that resolve neither way fall back to {@link #FALLBACK_116} so that a
 * world can always be generated, and are reported as {@code unmapped} by {@link #mapping(String)}.
 *
 * <p>Scanning all 252 names of the 1.16 {@code GROUND_BLOCKS} pool against 26.3 gives
 * <b>249 hits / 3 misses</b>. None of the three misses is a rename: {@code cursor}, {@code ant} and
 * {@code book_box} are blocks that 20w14inf itself registered on top of 1.16, so they cannot exist
 * in a vanilla 26.3 registry. They are the only reason the fallback exists at all, and they are
 * <i>not</i> hard-coded to our own blocks: see {@link #MOD_BLOCK_MAP}.
 */
public final class BlockMapper {

    /** 1.16 {@code minecraft:} path used when a name cannot be resolved in 26.3. */
    public static final String FALLBACK_116 = "stone";

    /** Namespace of the resolved identifiers. */
    public static final String NAMESPACE = "minecraft";

    /**
     * 1.16 → 26.3 renames, each verified against the 26.3 registry (old name gone, new name present).
     *
     * <p>None of them occurs in the 1.16 {@code GROUND_BLOCKS} pool (that pool is 249/252 directly
     * resolvable), but {@code grass_path}/{@code grass} do occur in the wider 1.16 block set and the
     * liquid branch of future milestones may pick from a larger pool.
     */
    private static final Map<String, String> ALIASES_116_TO_263 = aliases116To263();

    /**
     * 20w14-only blocks → the {@code infinity:} path we will register them under.
     *
     * <p>TODO(M6): fill this in once the mod registers its own content ({@code cursor}, {@code ant},
     * {@code book_box} at least). Until then every mod-only name falls back to {@link #FALLBACK_116}
     * and is flagged as unmapped; deliberately <b>empty</b> so M2a-1 never references a block that
     * does not exist yet.
     */
    private static final Map<String, String> MOD_BLOCK_MAP = Map.of();

    /** {@code infinity} namespace used for {@link #MOD_BLOCK_MAP} targets. */
    private static final String MOD_NAMESPACE = "infinity";

    private BlockMapper() {}

    /**
     * The 26.3 state for a 1.16 block name.
     *
     * @param name116 a 1.16 {@code minecraft:} path such as {@code warped_hyphae}; may be {@code null}
     * @return the resolved default state, or {@code minecraft:stone} when the name is unknown
     */
    public static BlockState resolve(String name116) {
        Mapping mapping = mapping(name116);
        Block block = lookup(mapping.namespace(), mapping.path());
        if (block == null) {
            // Impossible for a mapped name (mapping() already resolved it), but keeps this method
            // total if the registry is mutated between the two lookups.
            block = lookup(NAMESPACE, FALLBACK_116);
        }
        if (block == null) {
            throw new IllegalStateException("the 26.3 block registry has no minecraft:" + FALLBACK_116
                    + " (is the registry bootstrapped?)");
        }
        return block.defaultBlockState();
    }

    /** True when {@code name116} resolves to a real 26.3 block (directly or through an alias). */
    public static boolean isMapped(String name116) {
        return mapping(name116).mapped();
    }

    /**
     * Describes how {@code name116} maps, for {@code /infinity info} and diagnostics: the source name,
     * whether it is a rename, and the resolved identifier (or the fallback).
     */
    public static Mapping mapping(String name116) {
        String source = normalise(name116);

        String modTarget = MOD_BLOCK_MAP.get(source);
        if (modTarget != null && lookup(MOD_NAMESPACE, stripNamespace(modTarget)) != null) {
            return new Mapping(source, MOD_NAMESPACE, stripNamespace(modTarget), true);
        }

        String alias = ALIASES_116_TO_263.get(source);
        String candidate = alias != null ? alias : source;
        if (lookup(NAMESPACE, candidate) != null) {
            return new Mapping(source, NAMESPACE, candidate, true);
        }
        return new Mapping(source, NAMESPACE, FALLBACK_116, false);
    }

    /**
     * Human readable one-liner: {@code warped_hyphae -> minecraft:warped_hyphae},
     * {@code grass_path -> minecraft:dirt_path}, {@code cursor -> minecraft:stone (unmapped: cursor)}.
     */
    public static String display(String name116) {
        Mapping mapping = mapping(name116);
        StringBuilder sb = new StringBuilder()
                .append(mapping.source())
                .append(" -> ")
                .append(mapping.resolvedId());
        if (!mapping.mapped()) {
            sb.append(" (unmapped: ").append(mapping.source()).append(')');
        }
        return sb.toString();
    }

    /** The 26.3 identifier of the mapping, e.g. {@code minecraft:dirt_path}. */
    public static String resolvedId(String name116) {
        return mapping(name116).resolvedId();
    }

    /**
     * The outcome of {@link #mapping(String)}.
     *
     * @param source    the 1.16 path that was asked for (namespace stripped)
     * @param namespace namespace of the resolved identifier
     * @param path      path of the resolved identifier
     * @param mapped    false when the source could not be resolved and the fallback is used
     */
    public record Mapping(String source, String namespace, String path, boolean mapped) {

        /** The full {@code namespace:path} of the resolution. */
        public String resolvedId() {
            return namespace + ":" + path;
        }

        /** True when the source resolved through {@link #ALIASES_116_TO_263} rather than directly. */
        public boolean aliased() {
            return mapped && !source.equals(path);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------

    private static Block lookup(String namespace, String path) {
        if (path == null || path.isEmpty() || !Identifier.isValidPath(path)) {
            return null;
        }
        Identifier id = Identifier.fromNamespaceAndPath(namespace, path);
        // `Registry#get(Identifier)` returns Optional<Holder.Reference<Block>> since 1.21.x, so the
        // value lookup is the direct one; getOptional keeps it null free.
        return BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
    }

    /** Strips a leading {@code minecraft:}/{@code modid:} namespace and any surrounding whitespace. */
    private static String normalise(String name116) {
        if (name116 == null) {
            return "";
        }
        String trimmed = name116.strip();
        int colon = trimmed.indexOf(':');
        if (colon >= 0) {
            trimmed = trimmed.substring(colon + 1);
        }
        return trimmed;
    }

    private static String stripNamespace(String name) {
        int colon = name.indexOf(':');
        String path = colon >= 0 ? name.substring(colon + 1) : name;
        int slash = path.indexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static Map<String, String> aliases116To263() {
        Map<String, String> aliases = new LinkedHashMap<>();
        // 1.17 (21w13a): grass paths became dirt paths.
        aliases.put("grass_path", "dirt_path");
        // 1.20.3 (23w45a): the grass plant became short_grass.
        aliases.put("grass", "short_grass");
        return Map.copyOf(aliases);
    }
}
