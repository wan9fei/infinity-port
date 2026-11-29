package net.jhjack.infinity.world.special;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.jhjack.infinity.InfinityMod;

/**
 * The G-series framework: the 43 hard-coded ids and the class each one is implemented in, plus the
 * bootstrap that loads them.
 *
 * <h2>Why a table plus reflection</h2>
 * Six batches implement 43 dimensions in parallel. If each one added a branch to a {@code switch} in
 * {@code DimensionManager}/{@code DimensionTypeFactory}, every merge would conflict. Instead the
 * framework knows the ids and the <b>class names</b> of {@link #IDS_TO_CLASSES} and loads whatever
 * exists:
 *
 * <pre>
 * SpecialDimensions.bootstrap()
 *   for each distinct class name in IDS_TO_CLASSES:
 *       Class.forName(name)            // absent  -> DEBUG, skipped (batch not written yet)
 *       getMethod("register").invoke() // present -> the class registers its instances itself
 * </pre>
 *
 * <p>So a missing batch is not an error: that id simply keeps the generic random dimension until its
 * class lands, and the other batches keep working. A class that exists but throws is logged as ERROR
 * (with its cause) and does not stop the rest.
 *
 * <h2>Naming convention (fixed; batches must follow it)</h2>
 * <pre>
 * net.jhjack.infinity.world.special.g01.G01Dimension      // G01 .. G13, G15 .. G40
 * net.jhjack.infinity.world.special.g14.G14Dimension      // one class, three ids (red/green/blue)
 * net.jhjack.infinity.world.special.lastpage.LastPageDimension
 * </pre>
 *
 * <p>The class must expose {@code public static void register()} and register one instance per id
 * into {@link SpecialDimensionRegistry} (see {@link SpecialDimension} for the skeleton).
 *
 * <h2>Id semantics</h2>
 * {@link #IDS_TO_CLASSES} covers all 43 ids; {@link #isKnown(int)} asks the table, while
 * {@link #isSpecial(int)} asks the registry (i.e. "is an implementation loaded?"). The client render
 * hooks use {@link SpecialDimensionIds#isSpecial(int)} (the table), because they must leave every
 * hard-coded dimension alone — implemented or not.
 */
public final class SpecialDimensions {

    /** Package all G-series classes live in. */
    public static final String SPECIAL_PACKAGE = "net.jhjack.infinity.world.special.";

    /**
     * All 43 ids → implementation class name, in code order (G01..G40, then LastPage).
     *
     * <p>G14's three ids ({@code red}/{@code green}/{@code blue}) point at the same class; bootstrap
     * loads each class once, and {@code G14Dimension.register()} registers its three instances.
     */
    public static final Map<Integer, String> IDS_TO_CLASSES = table();

    /** Guards the one-shot bootstrap; volatile so an early {@link #isBootstrapped()} read is safe. */
    private static volatile boolean bootstrapped;

    private SpecialDimensions() {}

    // ---------------------------------------------------------------------------------------
    // Bootstrap
    // ---------------------------------------------------------------------------------------

    /**
     * Loads and registers every implemented G-series dimension.
     *
     * <p>Idempotent and safe to call before any server exists: it only loads classes and fills
     * {@link SpecialDimensionRegistry}. Called once from {@code InfinityMod#onInitialize}.
     */
    public static void bootstrap() {
        if (bootstrapped) {
            return;
        }
        synchronized (SpecialDimensions.class) {
            if (bootstrapped) {
                return;
            }
            bootstrapped = true;
        }

        ClassLoader loader = SpecialDimensions.class.getClassLoader();
        // G14 lists its class three times; loading it once is enough and keeps the duplicate-warning
        // out of the log.
        Set<String> classNames = new LinkedHashSet<>(IDS_TO_CLASSES.values());
        int present = 0;
        for (String className : classNames) {
            if (bootstrapClass(className, loader)) {
                present++;
            }
        }
        // Ids that exist in the tables but whose batch has not landed yet: DEBUG only, they are the
        // normal state of a partially implemented G-series.
        int registered = SpecialDimensionRegistry.size();
        InfinityMod.LOGGER.info(
                "[special] bootstrap: {} id(s) in the table, {}/{} class(es) present, "
                        + "{} dimension(s) registered: {}",
                IDS_TO_CLASSES.size(), present, classNames.size(), registered,
                SpecialDimensionRegistry.describe());
    }

    /**
     * Loads one class and calls its {@code static void register()}.
     *
     * <p>Package visible so the test can exercise the three failure modes directly (missing class,
     * missing method, throwing {@code register()}) without faking the whole table.
     *
     * @return true when the class was present and its {@code register()} returned normally
     */
    static boolean bootstrapClass(String className, ClassLoader loader) {
        Objects.requireNonNull(className, "className");
        try {
            Class<?> type = Class.forName(className, true, loader);
            Method register = type.getMethod("register");
            register.invoke(null);
            InfinityMod.LOGGER.debug("[special] {} registered", className);
            return true;
        } catch (ClassNotFoundException | NoClassDefFoundError notYet) {
            // The batch has not written the class yet: this is the expected state, not a failure.
            InfinityMod.LOGGER.debug("[special] {} not implemented yet ({})",
                    className, notYet.toString());
            return false;
        } catch (NoSuchMethodException missingRegister) {
            InfinityMod.LOGGER.error("[special] {} has no 'public static void register()'",
                    className, missingRegister);
            return false;
        } catch (InvocationTargetException broken) {
            InfinityMod.LOGGER.error("[special] {}.register() threw {}",
                    className, broken.getCause() == null ? broken.toString() : broken.getCause().toString(),
                    broken.getCause() == null ? broken : broken.getCause());
            return false;
        } catch (ReflectiveOperationException | LinkageError broken) {
            // IllegalAccessException, static-initialiser failures, missing transitive class, ...
            InfinityMod.LOGGER.error("[special] {} could not be registered ({})",
                    className, broken.toString(), broken);
            return false;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Lookups (used by DimensionManager / DimensionTypeFactory and diagnostics)
    // ---------------------------------------------------------------------------------------

    /** The registered implementation of {@code id}, or {@code null} when that batch is not present. */
    public static SpecialDimension forId(int id) {
        return SpecialDimensionRegistry.forId(id);
    }

    /** True when {@code id} is one of the 43 hard-coded ids (implemented or not). */
    public static boolean isKnown(int id) {
        return IDS_TO_CLASSES.containsKey(id);
    }

    /** True when an implementation of {@code id} is registered (i.e. the id is special <i>now</i>). */
    public static boolean isSpecial(int id) {
        return SpecialDimensionRegistry.isSpecial(id);
    }

    /**
     * The name of {@code id}: registered implementation first, then the static table.
     *
     * @return {@code null} for a non-special id
     */
    public static String name(int id) {
        return SpecialDimensionRegistry.name(id);
    }

    /** Registered dimensions, in registration order. */
    public static Collection<SpecialDimension> all() {
        return SpecialDimensionRegistry.all();
    }

    public static boolean isBootstrapped() {
        return bootstrapped;
    }

    /** The implementation class name of {@code id}, or {@code null} for a non-special id. */
    public static String className(int id) {
        return IDS_TO_CLASSES.get(id);
    }

    /**
     * Test hook: forget the bootstrapped flag so the next {@link #bootstrap()} registers again.
     * Does <b>not</b> clear the registry (callers decide); {@code SpecialDimensionRegistry#clear()}
     * does that.
     */
    public static synchronized void resetBootstrapForTests() {
        bootstrapped = false;
    }

    // ---------------------------------------------------------------------------------------
    // The 43-entry table
    // ---------------------------------------------------------------------------------------

    private static Map<Integer, String> table() {
        Map<Integer, String> table = new LinkedHashMap<>(48);
        table.put(SpecialDimensionIds.G01, g(1));
        table.put(SpecialDimensionIds.G02, g(2));
        table.put(SpecialDimensionIds.G03, g(3));
        table.put(SpecialDimensionIds.G04, g(4));
        table.put(SpecialDimensionIds.G05, g(5));
        table.put(SpecialDimensionIds.G06_SHAPES, g(6));
        table.put(SpecialDimensionIds.G07, g(7));
        table.put(SpecialDimensionIds.G08, g(8));
        table.put(SpecialDimensionIds.G09, g(9));
        table.put(SpecialDimensionIds.G10, g(10));
        table.put(SpecialDimensionIds.G11, g(11));
        table.put(SpecialDimensionIds.G12, g(12));
        table.put(SpecialDimensionIds.G13, g(13));
        // G14: one class, three ids (red / green / blue).
        table.put(SpecialDimensionIds.G14_RED, g(14));
        table.put(SpecialDimensionIds.G14_GREEN, g(14));
        table.put(SpecialDimensionIds.G14_BLUE, g(14));
        table.put(SpecialDimensionIds.G15, g(15));
        table.put(SpecialDimensionIds.G16, g(16));
        table.put(SpecialDimensionIds.G17, g(17));
        table.put(SpecialDimensionIds.G18, g(18));
        table.put(SpecialDimensionIds.G19, g(19));
        table.put(SpecialDimensionIds.G20, g(20));
        table.put(SpecialDimensionIds.G21, g(21));
        table.put(SpecialDimensionIds.G22, g(22));
        table.put(SpecialDimensionIds.G23, g(23));
        table.put(SpecialDimensionIds.G24, g(24));
        table.put(SpecialDimensionIds.G25, g(25));
        table.put(SpecialDimensionIds.G26, g(26));
        table.put(SpecialDimensionIds.G27, g(27));
        table.put(SpecialDimensionIds.G28, g(28));
        table.put(SpecialDimensionIds.G29, g(29));
        table.put(SpecialDimensionIds.G30, g(30));
        table.put(SpecialDimensionIds.G31, g(31));
        table.put(SpecialDimensionIds.G32, g(32));
        table.put(SpecialDimensionIds.G33, g(33));
        table.put(SpecialDimensionIds.G34, g(34));
        table.put(SpecialDimensionIds.G35, g(35));
        table.put(SpecialDimensionIds.G36, g(36));
        table.put(SpecialDimensionIds.G37, g(37));
        table.put(SpecialDimensionIds.G38, g(38));
        table.put(SpecialDimensionIds.G39, g(39));
        table.put(SpecialDimensionIds.G40_HOLES, g(40));
        table.put(SpecialDimensionIds.LAST_PAGE, SPECIAL_PACKAGE + "lastpage.LastPageDimension");
        return Collections.unmodifiableMap(table);
    }

    /** {@code net.jhjack.infinity.world.special.g07.G07Dimension}. */
    private static String g(int number) {
        String packageName = SPECIAL_PACKAGE + String.format(Locale.ROOT, "g%02d", number);
        return packageName + "." + String.format(Locale.ROOT, "G%02dDimension", number);
    }
}
