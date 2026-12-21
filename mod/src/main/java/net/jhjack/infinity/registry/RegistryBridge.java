package net.jhjack.infinity.registry;

import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.ResourceKey;

/**
 * Registers entries into an already-frozen {@link Registry} at runtime.
 *
 * <h2>Why reflection instead of a mixin</h2>
 * {@link MappedRegistry} in 26.3:
 * <ul>
 *   <li>{@code private boolean frozen;}</li>
 *   <li>{@code private MappedRegistry.TagSet<T> allTags = TagSet.unbound();}</li>
 *   <li>{@code validateWrite} throws {@code "Registry is already frozen"} once frozen</li>
 *   <li>there is <b>no</b> unfreeze API at all</li>
 * </ul>
 * The registries handed out by {@code MinecraftServer.registryAccess()} and by the client's
 * {@code ClientPacketListener} are real {@link MappedRegistry} instances but are declared as
 * {@link Registry}, so the reflective write targets the concrete {@code frozen} field.
 *
 * <h2>Re-freezing</h2>
 * {@code register()} only adds the value to {@code byValue}/{@code byId}; it does <i>not</i> bind
 * the {@code Holder.Reference}'s value. Binding happens inside {@code freeze()}
 * ({@code byValue.forEach((value, holder) -> holder.bindValue(value))}). So after registering we
 * must either
 * <ol>
 *   <li>re-run {@code freeze()} — but it throws {@code "Tags already present before freezing"}
 *       because {@code allTags} is already bound, hence the {@code TagSet.unbound()} reset, or</li>
 *   <li>bind the single new holder directly via {@code Holder$Reference.bindValue}.</li>
 * </ol>
 * We try (1) first and fall back to (2). Everything here must run on the thread that owns the
 * registry (server thread / client thread); this class does no scheduling of its own.
 */
public final class RegistryBridge {

    private static final String FIELD_FROZEN = "frozen";
    private static final String FIELD_ALL_TAGS = "allTags";
    private static final String TAGSET_CLASS = "net.minecraft.core.MappedRegistry$TagSet";
    private static final String METHOD_UNBOUND = "unbound";

    private RegistryBridge() {}

    /** Flips {@code MappedRegistry.frozen} back to {@code false}. Returns the previous value. */
    public static boolean unfreeze(Registry<?> registry) {
        requireMappedRegistry(registry);
        boolean wasFrozen = Boolean.TRUE.equals(Reflect.<Boolean>get(registry, FIELD_FROZEN));
        Reflect.set(registry, FIELD_FROZEN, Boolean.FALSE);
        InfinityMod.LOGGER.debug("[bridge] unfroze {} (wasFrozen={})", describe(registry), wasFrozen);
        return wasFrozen;
    }

    /**
     * Registers {@code value} under {@code key} into a (possibly frozen) registry and returns the
     * bound registry holder so callers can use it in a {@code LevelStem}.
     */
    public static <T> Holder.Reference<T> register(Registry<T> registry, ResourceKey<T> key, T value) {
        requireMappedRegistry(registry);

        unfreeze(registry);

        @SuppressWarnings("unchecked")
        WritableRegistry<T> writable = (WritableRegistry<T>) registry;
        Holder.Reference<T> holder = writable.register(key, value, RegistrationInfo.BUILT_IN);

        refreeze(registry);
        // Re-freezing normally binds every holder, but the tag check can stop freeze() early on a
        // registry that already has tags (BIOME does, DIMENSION_TYPE does not). Binding the single new
        // holder is idempotent, so it is the safe fallback either way.
        if (!holder.isBound()) {
            InfinityMod.LOGGER.warn("[bridge] {} was not bound by freeze(); binding the holder directly",
                    key.identifier());
            bindValueDirect(holder, value);
        }

        InfinityMod.LOGGER.info("[bridge] registered {} -> id={} (holderBound={})",
                key.identifier(), registry.getId(value), holder.isBound());
        return holder;
    }

    /** Bind a related group in a single freeze pass. Call only on the registry owner thread. */
    public static <T> void registerBatch(Registry<T> registry, java.util.Map<ResourceKey<T>, T> entries) {
        if (entries.isEmpty()) return;
        requireMappedRegistry(registry);
        @SuppressWarnings("unchecked")
        WritableRegistry<T> writable = (WritableRegistry<T>) registry;
        java.util.Map<Holder.Reference<T>, T> added = new java.util.LinkedHashMap<>();
        unfreeze(registry);
        try {
            entries.forEach((key, value) -> added.put(writable.register(key, value, RegistrationInfo.BUILT_IN), value));
        } finally {
            if (!refreeze(registry)) throw new IllegalStateException("Could not freeze " + describe(registry));
        }
        added.forEach((holder, value) -> {
            if (!holder.isBound()) bindValueDirect(holder, value);
        });
    }

    /**
     * Restores the frozen state: resets {@code allTags} to {@code TagSet.unbound()} (otherwise
     * {@code freeze()} throws "Tags already present before freezing") and calls {@code freeze()}.
     *
     * <p>Why the reset is safe: 26.3 keeps the real tag data in {@code frozenTags} and only rebuilds
     * the {@code allTags} view at the end of {@code freeze()} ({@code allTags = TagSet.fromMap(frozenTags)},
     * then {@code refreshTagsInHolders()}). Clearing the <i>view</i> therefore loses nothing —
     * {@code freeze()} re-creates it — and it is the only way past the "already frozen once" guard.
     * This matters for {@code Registries.BIOME}, whose tags must survive; registries without tags
     * ({@code DIMENSION_TYPE}) simply take the same path.
     *
     * @return {@code true} when the registry is frozen and usable afterwards
     */
    public static boolean refreeze(Registry<?> registry) {
        try {
            Reflect.set(registry, FIELD_ALL_TAGS,
                    Reflect.callStatic(Class.forName(TAGSET_CLASS), METHOD_UNBOUND));
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[bridge] could not reset allTags to TagSet.unbound(): {}", t.toString());
        }
        try {
            registry.freeze();
            InfinityMod.LOGGER.debug("[bridge] re-froze {} (frozen={})", describe(registry),
                    Reflect.<Boolean>get(registry, FIELD_FROZEN));
            return true;
        } catch (Throwable t) {
            if (String.valueOf(t.getMessage()).contains("Tags already present")) {
                // Only reachable when the reflective allTags reset failed above. freeze() has already
                // set frozen=true and bound every value by that point, and allTags is still the old
                // (bound) view, so the registry is in the desired state — do not treat it as an error.
                InfinityMod.LOGGER.warn("[bridge] {} could not re-freeze cleanly (tags already bound); "
                        + "the registry is frozen and bound, continuing", describe(registry));
                return true;
            }
            InfinityMod.LOGGER.error("[bridge] freeze() threw on {}: {}", describe(registry), t.toString());
            return false;
        }
    }

    /** Reads {@code MappedRegistry.frozen} (diagnostics only). */
    public static boolean isFrozen(Registry<?> registry) {
        requireMappedRegistry(registry);
        return Boolean.TRUE.equals(Reflect.<Boolean>get(registry, FIELD_FROZEN));
    }

    /** {@code Holder$Reference.bindValue} is {@code protected}; reach it reflectively. */
    private static <T> void bindValueDirect(Holder.Reference<T> holder, T value) {
        try {
            Reflect.method(Holder.Reference.class, "bindValue", Object.class).invoke(holder, value);
            InfinityMod.LOGGER.info("[bridge] bound holder value directly; holderBound={}", holder.isBound());
        } catch (Throwable t) {
            throw new IllegalStateException(
                    "[infinity/reflect] could not bind Holder.Reference value", t);
        }
    }

    private static void requireMappedRegistry(Registry<?> registry) {
        if (!(registry instanceof MappedRegistry<?>)) {
            throw new IllegalStateException(
                    "[infinity] expected a MappedRegistry but got "
                            + (registry == null ? "null" : registry.getClass().getName()));
        }
    }

    private static String describe(Registry<?> registry) {
        return registry.key().identifier().toString();
    }
}
