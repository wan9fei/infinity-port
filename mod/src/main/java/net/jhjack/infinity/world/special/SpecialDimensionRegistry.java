package net.jhjack.infinity.world.special;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.jhjack.infinity.InfinityMod;

/**
 * The id → {@link SpecialDimension} map filled by the G-series batches at bootstrap time.
 *
 * <p>Kept separate from {@link SpecialDimensions} (which owns the "id → class name" table and the
 * reflection) so that tests and diagnostics can talk about <i>registered implementations</i> without
 * touching the class-loading machinery.
 *
 * <p><b>First wins.</b> A duplicate registration is ignored with a WARN instead of replacing the
 * existing dimension: a class registered twice (re-running {@code bootstrap()}, a hot reload, two
 * batches fighting over one id) must never change what an already-created level means.
 *
 * <p>All methods are synchronized: registration happens on the initialising thread, reads happen on
 * the server thread, and the map is small enough that the lock does not matter.
 */
public final class SpecialDimensionRegistry {

    private static final Map<Integer, SpecialDimension> BY_ID = new LinkedHashMap<>(48);

    private SpecialDimensionRegistry() {}

    /**
     * Registers {@code dimension} under its {@link SpecialDimension#id()}.
     *
     * @return true when it was inserted, false when the id was already taken (the first wins)
     * @throws NullPointerException when {@code dimension} is null
     */
    public static synchronized boolean register(SpecialDimension dimension) {
        Objects.requireNonNull(dimension, "dimension");
        int id = dimension.id();
        if (SpecialDimensionIds.name(id) == null) {
            // Not a hard-coded id: almost certainly a typo'd constant in a batch class. Refusing keeps
            // the 43-id contract intact; a warning is loud enough to be noticed in the first log.
            InfinityMod.LOGGER.warn("[special] refusing to register '{}' ({}): id is not one of the {} "
                            + "hard-coded G-series ids", dimension.name(), id, SpecialDimensionIds.count());
            return false;
        }
        SpecialDimension existing = BY_ID.putIfAbsent(id, dimension);
        if (existing != null) {
            InfinityMod.LOGGER.warn("[special] duplicate registration for id {}: keeping '{}' ({}), "
                            + "ignoring '{}' ({})", id, existing.name(),
                    existing.getClass().getName(), dimension.name(), dimension.getClass().getName());
            return false;
        }
        InfinityMod.LOGGER.debug("[special] registered '{}' (id {}, {})",
                dimension.name(), id, dimension.getClass().getName());
        return true;
    }

    /** The registered implementation of {@code id}, or {@code null} when that batch has not landed. */
    public static synchronized SpecialDimension forId(int id) {
        return BY_ID.get(id);
    }

    /** True when an implementation is registered for {@code id} (a special id may exist without one). */
    public static synchronized boolean isSpecial(int id) {
        return BY_ID.containsKey(id);
    }

    /**
     * The name of {@code id}: the registered dimension's {@link SpecialDimension#name()}, falling back
     * to the static table of {@link SpecialDimensionIds} for ids whose batch is not written yet.
     *
     * @return {@code null} for a non-special id
     */
    public static synchronized String name(int id) {
        SpecialDimension dimension = BY_ID.get(id);
        return dimension != null ? dimension.name() : SpecialDimensionIds.name(id);
    }

    /** Registered dimensions, in registration order. */
    public static synchronized List<SpecialDimension> all() {
        return Collections.unmodifiableList(new ArrayList<>(BY_ID.values()));
    }

    public static synchronized int size() {
        return BY_ID.size();
    }

    /** {@code shapes (669175628), holes (894945615)}, for the bootstrap log line. */
    public static synchronized String describe() {
        List<String> names = new ArrayList<>(BY_ID.size());
        for (SpecialDimension dimension : BY_ID.values()) {
            names.add(dimension.describe());
        }
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    /**
     * Drops every registration and (re)enables {@link SpecialDimensions#bootstrap()}.
     *
     * <p>Test hook only: the production lifecycle registers once at mod initialisation and never
     * clears. It is public so batch tests (which live in their own packages) can exercise bootstrap
     * in isolation.
     */
    public static synchronized void clear() {
        BY_ID.clear();
    }
}
