package net.jhjack.infinity.world.special;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The 43 hard-coded ids of 20w14inf's {@code G}-series dimensions.
 *
 * <p>Every id in {@code docs/research/04-20w14-tables.json} ({@code customs}) is listed here exactly
 * once; the class name each one maps to lives in {@link SpecialDimensions#IDS_TO_CLASSES}. This class
 * is the <b>id/name source of truth</b> for the whole G-series:
 *
 * <ul>
 *   <li>{@link #isSpecial(int)} answers "is this one of the 43?" and is what the client-side render
 *       hooks use to leave the hard-coded dimensions alone (all 43 of them, not just the implemented
 *       ones);</li>
 *   <li>{@link #name(int)} is the canonical short name ({@code checkerboard}, {@code shapes}, …) and
 *       is used by {@code /infinity info} and by {@link SpecialDimensions#name(int)} as the fallback
 *       before a batch's own class is registered.</li>
 * </ul>
 *
 * <p>No Minecraft types: this is table data and must stay testable without a registry.
 */
public final class SpecialDimensionIds {

    // ---------------------------------------------------------------------------------------
    // G01 .. G40 (the code numbers of 20w14inf's {@code special} package, not the wiki numbering)
    // ---------------------------------------------------------------------------------------

    /** {@code checkerboard}. */
    public static final int G01 = 741472677;
    /** {@code basic}. */
    public static final int G02 = 236157810;
    /** {@code fleet}. */
    public static final int G03 = 1896587401;
    /** {@code ant}. */
    public static final int G04 = 726931095;
    /** {@code sponge}. */
    public static final int G05 = 233542201;
    /** {@code shapes} (G06): void world, one coloured shape per chunk. */
    public static final int G06_SHAPES = 669175628;
    /** {@code credits}. */
    public static final int G07 = 1929426645;
    /** {@code colors}. */
    public static final int G08 = 378547252;
    /** {@code chess}. */
    public static final int G09 = 94341406;
    /** {@code blacklight}. */
    public static final int G10 = 1174283440;
    /** {@code darkness}. */
    public static final int G11 = 1210674279;
    /** {@code brand}. */
    public static final int G12 = 344885676;
    /** {@code llama}. */
    public static final int G13 = 31674686;

    /** {@code red} (G14a): red channel only. */
    public static final int G14_RED = 2114493792;
    /** {@code green} (G14b): green channel only. */
    public static final int G14_GREEN = 1143264807;
    /** {@code blue} (G14c): blue channel only. */
    public static final int G14_BLUE = 1049823113;

    /** {@code missing}. */
    public static final int G15 = 1011847535;
    /** {@code library}. */
    public static final int G16 = 1902968744;
    /** {@code perfection}. */
    public static final int G17 = 264458659;
    /** {@code content}. */
    public static final int G18 = 1201319931;
    /** {@code bridges}. */
    public static final int G19 = 1113696725;
    /** {@code retro}. */
    public static final int G20 = 1384344230;
    /** {@code terminal}. */
    public static final int G21 = 214387762;
    /** {@code isolation}. */
    public static final int G22 = 1098962767;
    /** {@code skygrid}. */
    public static final int G23 = 927632079;
    /** {@code gallery}. */
    public static final int G24 = 307219718;
    /** {@code wall}. */
    public static final int G25 = 545072168;
    /** {@code notes}. */
    public static final int G26 = 1834117187;
    /** {@code patterns}. */
    public static final int G27 = 661885389;
    /** {@code nothing}. */
    public static final int G28 = 1036032341;
    /** {@code custom}. */
    public static final int G29 = 484336196;
    /** {@code slime}. */
    public static final int G30 = 1059552697;
    /** {@code spiral}. */
    public static final int G31 = 907661935;
    /** {@code tunnels}. */
    public static final int G32 = 1141490659;
    /** {@code busy}. */
    public static final int G33 = 1028465021;
    /** {@code message}. */
    public static final int G34 = 2003598857;
    /** {@code rooms}. */
    public static final int G35 = 985130845;
    /** {@code origin}. */
    public static final int G36 = 107712651;
    /** {@code pillars}. */
    public static final int G37 = 251137100;
    /** {@code decay}. */
    public static final int G38 = 1537997313;
    /** {@code zones}. */
    public static final int G39 = 1916276638;
    /** {@code holes} (G40): normal terrain with 0–3 air-shape holes per chunk. */
    public static final int G40_HOLES = 894945615;

    /** {@code last page} (trigger text hashes to this id). */
    public static final int LAST_PAGE = 1791460938;

    /** Name of {@link #G06_SHAPES}, also the {@code /warp} alias. */
    public static final String G06_NAME = "shapes";

    /** Name of {@link #G40_HOLES}. */
    public static final String G40_NAME = "holes";

    /** Id → canonical short name, in code order (G01..G40, then LastPage). */
    private static final Map<Integer, String> NAMES = names();

    /** All 43 ids in code order. */
    private static final int[] ALL = NAMES.keySet().stream().mapToInt(Integer::intValue).toArray();

    private SpecialDimensionIds() {}

    /** True for one of the 43 hard-coded ids (all of them, implemented or not). */
    public static boolean isSpecial(int id) {
        return NAMES.containsKey(id);
    }

    /**
     * The canonical name of a special dimension ({@code "checkerboard"}, {@code "shapes"}, …).
     *
     * @return {@code null} when {@code id} is not special
     */
    public static String name(int id) {
        return NAMES.get(id);
    }

    /** {@code "special=shapes"}, or {@code null} for a generated dimension (for the info command). */
    public static String describe(int id) {
        String name = name(id);
        return name == null ? null : "special=" + name;
    }

    /** All 43 ids, in code order (a fresh array: callers may sort/filter it). */
    public static int[] all() {
        return Arrays.copyOf(ALL, ALL.length);
    }

    /** The id → name table; immutable, in code order. */
    public static Map<Integer, String> namesTable() {
        return NAMES;
    }

    /** Number of hard-coded dimensions (43). */
    public static int count() {
        return NAMES.size();
    }

    private static Map<Integer, String> names() {
        Map<Integer, String> names = new LinkedHashMap<>(48);
        names.put(G01, "checkerboard");
        names.put(G02, "basic");
        names.put(G03, "fleet");
        names.put(G04, "ant");
        names.put(G05, "sponge");
        names.put(G06_SHAPES, G06_NAME);
        names.put(G07, "credits");
        names.put(G08, "colors");
        names.put(G09, "chess");
        names.put(G10, "blacklight");
        names.put(G11, "darkness");
        names.put(G12, "brand");
        names.put(G13, "llama");
        names.put(G14_RED, "red");
        names.put(G14_GREEN, "green");
        names.put(G14_BLUE, "blue");
        names.put(G15, "missing");
        names.put(G16, "library");
        names.put(G17, "perfection");
        names.put(G18, "content");
        names.put(G19, "bridges");
        names.put(G20, "retro");
        names.put(G21, "terminal");
        names.put(G22, "isolation");
        names.put(G23, "skygrid");
        names.put(G24, "gallery");
        names.put(G25, "wall");
        names.put(G26, "notes");
        names.put(G27, "patterns");
        names.put(G28, "nothing");
        names.put(G29, "custom");
        names.put(G30, "slime");
        names.put(G31, "spiral");
        names.put(G32, "tunnels");
        names.put(G33, "busy");
        names.put(G34, "message");
        names.put(G35, "rooms");
        names.put(G36, "origin");
        names.put(G37, "pillars");
        names.put(G38, "decay");
        names.put(G39, "zones");
        names.put(G40_HOLES, G40_NAME);
        names.put(LAST_PAGE, "lastpage");
        return Collections.unmodifiableMap(names);
    }

    @Override
    public String toString() {
        return "SpecialDimensionIds[count=" + NAMES.size() + "]";
    }
}
