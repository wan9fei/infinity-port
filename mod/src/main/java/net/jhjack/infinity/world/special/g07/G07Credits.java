package net.jhjack.infinity.world.special.g07;

/**
 * 20w14inf's G07 credits text plus the geometry that turns it into blocks.
 *
 * <h2>Original</h2>
 * <pre>
 * // G07.readCredits(): the jar root /credits.txt, one string per line ({@code BufferedReader#lines})
 * // G07.Generator#fillFromNoise: for each of the four 8x8 sub-cells of a chunk
 * int i = chunkPos.x * 2, j = chunkPos.z * 2;
 * tryPrintChar(chunkaccess, j, i, 0, 0);  // (k, l) = (x sub-cell, z sub-cell)
 * tryPrintChar(chunkaccess, j, i, 1, 0);
 * tryPrintChar(chunkaccess, j, i, 0, 1);
 * tryPrintChar(chunkaccess, j, i, 1, 1);
 *
 * void tryPrintChar(ChunkAccess chunk, int i, int j, int k, int l) {
 *     int cellX = j + k;                      // = chunkX*2 + k
 *     int cellZ = i + l;                      // = chunkZ*2 + l
 *     if (cellZ &gt;= credits.length) return;
 *     String line = credits[cellZ];
 *     if (cellX &gt;= line.length()) return;
 *     CharFeature.place(new BlockPos(8 * k, 20, 8 * l),
 *             new CharConfiguration(NETHERITE_BLOCK provider, line.charAt(cellX),
 *                                                            OctahedralGroup.ROT_90_X_NEG),
 *             pos -&gt; chunk.setBlockState(pos, NETHERITE_BLOCK));
 * }
 * </pre>
 *
 * <p>{@code ROT_90_X_NEG} maps {@code EAST} to {@code EAST} and {@code DOWN} to {@code SOUTH},
 * so the eight glyph rows run towards +Z and the eight pixels of a row towards +X: the text lies
 * flat at {@code y = 20}, one block thick, readable from above. A character in cell
 * {@code (cellX, cellZ)} therefore occupies
 * {@code x = 8*cellX + col, z = 8*cellZ + row}.
 *
 * <h2>What the port reproduces</h2>
 * The text is the original {@code /credits.txt} (428 lines), the font is the needed subset of
 * {@code /chars.bin} ({@link G07Font}), the material is {@code minecraft:netherite_block} and
 * the layer is {@code y = 20}. Measured against the original assets the text spans
 * {@code x 0..1972}, {@code z 2..3423} and 61131 blocks - the wiki's "ends at
 * (1972, 20, 3422)" is this text (one row of a descender aside).
 *
 * <p>The array below is generated from the two assets; edit {@code G07Font} and this class
 * together if the font ever has to change.
 */
final class G07Credits {

    /** {@code new BlockPos(8 * k, 20, 8 * l)}: the single layer the credits are printed on. */
    public static final int LAYER_Y = 20;
    /** {@code CharFeature} prints one 8x8 glyph per character. */
    public static final int CELL_BLOCKS = 8;

    /** The original {@code /credits.txt}, line by line ({@code BufferedReader#lines()}). */
    private static final String[] LINES = {
            "============",
            "Minecraft Team",
            "============",
            "",
            "Original Creator",
            "          Markus Persson",
            "",
            "Chief Creative Officer",
            "          Jens Bergensten",
            "",
            "Producers",
            "          Adrian \u00d6sterg\u00e5rd",
            "          Dejan Dimic",
            "          Fredrik Telenius",
            "          Isabella Arningsmark",
            "",
            "Lead Engineer",
            "          Nathan Adams",
            "",
            "Game Developers",
            "          Agnes Larsson",
            "          Bartosz Bok",
            "          Cory Scheviak",
            "          Erik Broes",
            "          Georgii Gavrichev",
            "          Josh Letellier",
            "          Maria Lem\u00f3n",
            "          Michael Stoyke",
            "          Thomas Guimbreti\u00e8re",
            "",
            "Launcher Tech Lead",
            "          Mikael Hedberg",
            "",
            "Launcher Developers",
            "          Petr Mr\u00e1zek",
            "",
            "Realms Tech Lead",
            "          Alexander Torstling",
            "",
            "Realms Developers",
            "          Alexandre Pretto Nunes",
            "          Alexander \u00d6stman",
            "          Billy Sj\u00f6berg",
            "          Brian Threvathan",
            "          Christoffer Hammarstr\u00f6m",
            "          Erik Bylund",
            "          Henning Erlandsen",
            "          Magnus J\u00e4derberg",
            "          M\u00e1rcio Oliveira",
            "          Niclas Unnervik",
            "          Sina Tamanna",
            "          Tomas Alaeus",
            "",
            "Minecraft Content Lead",
            "          Marc Watson",
            "",
            "Minecraft Content Coordinator",
            "          Adam Martinsson",
            "          Matthew Dryden",
            "          Oskar Thysell",
            "          Sara Lempi\u00e4inen",
            "",
            "Art Directors",
            "          Johan Aronsson",
            "          Markus Toivonen",
            "          Martin Johansson",
            "          Ninni Landin",
            "",
            "Graphics Artists",
            "          Jasper Boerstra",
            "          Mattis Grahm",
            "",
            "User Experience Design",
            "          Lily Ekman",
            "          Oscar Nilsson",
            "",
            "Lead User Experience Developers",
            "          Sebastian Hindefelt",
            "          Paulo Ragonha",
            "",
            "User Experience Developers",
            "          Albin Odervall",
            "          Anna P\u00e4\u00e4rni",
            "          Dario Vodopivec",
            "          Emelie Sidesi\u00f6",
            "          Michael Nov\u00e9n",
            "          Oleg Kozitsyn",
            "",
            "Lead Sound Designer",
            "          Samuel \u00c5berg",
            "",
            "Sound Design",
            "          Daniel Rosenfeld",
            "          Kevin Martinez",
            "          Peter Hont",
            "",
            "Music composed by",
            "          Daniel Rosenfeld",
            "",
            "Writing",
            "          Julian Gough",
            "",
            "Developers of Mo\u2019 Creatures",
            "          Dan Roque",
            "          John Olarte (DrZhark)",
            "          Kent Christian Jensen",
            "",
            "========",
            "Mojang",
            "========",
            "",
            "Chief Executive Officer",
            "          Jonas M\u00e5rtensson",
            "",
            "Chief Operations Officer",
            "          Ulrika H\u00f6jg\u00e5rd",
            "",
            "Chief Technology Officer",
            "          Mike Carlson",
            "",
            "Chief Brand Officer",
            "          Lydia Winters",
            "",
            "Chief Content Officer",
            "          Vu Bui",
            "",
            "Human Resources",
            "          Maja Samuelsson",
            "          Viktoria Petersson",
            "",
            "Director of Finance",
            "          Marina Kostesic",
            "",
            "Director of New Games",
            "          Patrick Liu",
            "",
            "Game Director",
            "          M\u00e5ns Olson",
            "",
            "Game Designers",
            "          Christian Berg",
            "          Max Herngren",
            "",
            "Lead Game Developers",
            "          Kristoffer Jelbring",
            "          Niklas B\u00f6restam",
            "",
            "Game Developers",
            "          Adrian Toncean",
            "          Anton Arbring",
            "          Aron Nieminen",
            "          Christan Berg",
            "          Daniel Wustenhoff",
            "          Jakob Ryd\u00e9n",
            "          Jon Maiga",
            "          M\u00e5rten Helander",
            "",
            "Art Leads",
            "          Daniel Bj\u00f6rkefors",
            "          Telemachus Stavropoulos",
            "",
            "Graphic Designers",
            "          Wiktor Persson",
            "          Markus Karlsson",
            "",
            "3D/VFX",
            "          Christian Nordgren",
            "          Jakob Gavelli",
            "",
            "Lead System Engineers",
            "          Jifeng Zhang",
            "          Robert Sj\u00f6dahl",
            "          Torbj\u00f6rn Allard",
            "",
            "System Developers",
            "          Anders Martini",
            "          Maksim Ivanov",
            "          Maria Katsourani",
            "          Mikael Malmqvist",
            "          Joakim Ejenstam",
            "          Jonas Bergstr\u00f6m",
            "          Petter Gisslen",
            "          P\u00e4r Axelsson",
            "          Stefan Torstensson",
            "          Wenlan Yang",
            "",
            "Experience Design",
            "          Daniel Feldt",
            "",
            "Director of Business Development",
            "          Patrick Geuder",
            "",
            "Production Director",
            "          Olof Carlson Sandvik",
            "",
            "Head of Creative Production",
            "          Sheila Ho",
            "",
            "Production Manager",
            "          Klas Hammarstr\u00f6m",
            "",
            "Producers",
            "          Adele Major",
            "          David Nisshagen",
            "          Hampus Nilsson",
            "          Johannes Fridd",
            "          Kaya Hatcher",
            "          Lisa Kempe",
            "          Moira Ingeltun",
            "          Nicolette Suraga",
            "          Sarah Carton",
            "          Sebastian Falk",
            "          \u00c5sa Skogstr\u00f6m",
            "",
            "Project Managers",
            "          Isabella Balk",
            "",
            "Director of Creative Communications",
            "          Owen Jones",
            "",
            "Head of Marketing Communications",
            "          Thomas Wiborgh",
            "",
            "Creative Communications Assistant",
            "          Per Landin",
            "          Tom Stone",
            "",
            "Head of Community Relations",
            "          Karim Walld\u00e9n",
            "",
            "Community Relations Coordinator",
            "          Josefin Olsson",
            "",
            "Head of Social Media",
            "          Alice L\u00f6fgren",
            "",
            "Customer Support Team Lead",
            "          Mattias Victorin",
            "",
            "Customer Support",
            "          Anna Lundgren",
            "          Andreas Thomasson",
            "          Antonia Kousathana",
            "          Cecilia Flum\u00e9",
            "          Cim Borg",
            "          David Stuart Dahlgren",
            "          Ellie Ashrafi",
            "          Fredrik Sandstr\u00f6m",
            "          Freja Fors",
            "          Jonny Hair",
            "          Nasim Derakhshan",
            "          Nima Tolouifar",
            "          Patrik S\u00f6dergren",
            "          Rui Ribeiro",
            "          Sarah M\u00e5rtensson",
            "",
            "Office Manager",
            "          Siri Hoel Andersson",
            "",
            "Office Coordinators",
            "          Aleksandra Zajac",
            "          Jo\u00ebl \u00c4lveroth",
            "",
            "Reception Manager",
            "          Chaimae Truving",
            "",
            "Financial Accountant",
            "          Josefina Axelsson",
            "",
            "IT Wizards",
            "          Cesar Sima Falck",
            "          Shoghi Cervantes",
            "",
            "Product Designer Team Lead",
            "          Amanda Str\u00f6m",
            "",
            "Product Designers",
            "          Filip Thoms",
            "          Jennifer Hammervald",
            "          Sherin Kwan",
            "",
            "Motion Graphics Designer",
            "          Kim Petersen",
            "",
            "Intellectual Property Enforcement Team Lead",
            "          Olle Personne",
            "",
            "Intellectual Property Enforcement Agents",
            "          Mathias Andersson",
            "          Matilda \u00c5kerman",
            "          Marcus Forss",
            "          Sylvia Chen",
            "          Johan Hedlund",
            "",
            "===========",
            "Mojang Alumni",
            "===========",
            "",
            "Chief Executive Officers",
            "          Carl Manneh",
            "",
            "Chief Finance Officer",
            "          Karin Severinson",
            "",
            "Chief Technology Officer",
            "          Rikard Herlitz",
            "",
            "Project Directors",
            "          Jakob Pors\u00e9r",
            "",
            "Production Director",
            "          Daniel Kaplan",
            "",
            "Game Director",
            "          Henrik Pettersson",
            "",
            "Producers",
            "          Marie St\u00e5lkrantz",
            "",
            "Assistant Producers",
            "          Warren Loo",
            "",
            "Game Developers",
            "          Christian Westman",
            "          Daniel Frisk",
            "          Isaac de la Vega",
            "          Jakob Pogulis",
            "          Johan Bernhardsson",
            "          Magnus Bentling",
            "          Markus Arvidsson",
            "          Nathan Gilbert",
            "          Ryan Holtz",
            "          Tobias M\u00f6llstam",
            "",
            "3D/VFX",
            "          Elin \u00d6lund Forsling",
            "",
            "User Experience Design Director",
            "          Tobias Ahlin",
            "",
            "Additional Programming",
            "          Elliot 'Hippoplatimus' Segal",
            "          Paul Spooner",
            "          Ryan 'Scaevolus' Hitchman",
            "",
            "Lead System Engineers",
            "          Tom Miles",
            "          Tomas Sommar",
            "",
            "System Developers",
            "          Leonard Gram",
            "          Martin Odhelius",
            "",
            "Realms Developers",
            "          Amir Moulavi",
            "          David Marby",
            "          Johnny Sj\u00f6\u00f6",
            "          Mats Henricson",
            "          Philip Vieira",
            "",
            "Graphics Artists",
            "          Kristoffer Zetterstrand",
            "          Poi Poi Chen",
            "",
            "Head of Social Media",
            "          Amelia Dale",
            "",
            "Merchandise Art Director",
            "          Alexis Holmqvist",
            "",
            "Additional Graphics",
            "          Jonatan P\u00f6lj\u00f6",
            "          Mariana Graham Ramirez",
            "",
            "Creative Communications Manager",
            "          Martin Davies",
            "",
            "Creative Communications Assistant",
            "          Emily Richardson",
            "",
            "Business Intelligence",
            "          Brynj\u00f3lfur Erlingsson",
            "",
            "Customer Support",
            "          Amelia Lindroth Henriksson",
            "          Ana Barata Martins",
            "          Andreas Andersson",
            "          Andreas J\u00f6rgensen",
            "          Angehlica Walling",
            "          Annika Tripke-Lund",
            "          Anton Albiin",
            "          Carl Johnsson",
            "          Dante Stjernberg",
            "          David Carlsson",
            "          Elin Frykholm",
            "          Eliza Hearsum",
            "          Erik Nordberg",
            "          Fredrik Henriksson",
            "          Henrik Davallius",
            "          Henry Shi",
            "          Joe Liu",
            "          Kevin Vesterlund",
            "          Mike Till",
            "          Nicole Jansson",
            "          Rabi Hadad",
            "          Robert Miskiewicz",
            "          Robin Cocks",
            "          Robin Thunstr\u00f6m",
            "          Theodor Colbing",
            "",
            "Office Managers",
            "          Alex Andersson",
            "          Charlotte Wredesj\u00f6",
            "          Jill Curran",
            "          Linn Hultman",
            "          Mikaela Prim",
            "",
            "============",
            "Special Thanks",
            "============",
            "          Daniel Brynolf",
            "          Pontus Hammarberg",
            "",
            "",
            "",
            "",
            "",
            "\"Twenty years from now you will be more disappointed by the things that you didn't do than by the ones you did do. So throw off the bowlines. Sail away from the safe harbor. Catch the trade winds in your sails. Explore. Dream. Discover.\" - Unknown",
    };

    private G07Credits() {}

    /** Number of lines of the credits text (the original {@code credits.length}). */
    public static int lineCount() {
        return LINES.length;
    }

    /** The raw text of line {@code index}, or {@code null} when outside the text. */
    public static String line(int index) {
        return index >= 0 && index < LINES.length ? LINES[index] : null;
    }

    /** The character in cell {@code (cellX, cellZ)}, or {@code 0} when the text has no cell there. */
    public static char cellChar(int cellX, int cellZ) {
        String text = line(cellZ);
        if (text == null || cellX < 0 || cellX >= text.length()) {
            return 0;
        }
        return text.charAt(cellX);
    }

    /**
     * True when the credits put a netherite block at {@code (x, y, z)}.
     *
     * <p>Only {@code y == 20} carries blocks; the glyph row is {@code z &amp; 7} and the pixel
     * column {@code x &amp; 7} (see the class comment for the {@code ROT_90_X_NEG} mapping).
     */
    public static boolean isBlock(int x, int y, int z) {
        if (y != LAYER_Y) {
            return false;
        }
        return G07Font.isLit(cellChar(x >> 3, z >> 3), z & 7, x & 7);
    }

    /**
     * A safe arrival point: one block above the first lit pixel of the first line.
     *
     * <p>The original {@code getSpawnHeight()} is 30, which would drop the player ten blocks
     * onto the text before the first step; landing on the text keeps the arrival free of fall
     * damage.
     */
    public static int[] spawn() {
        for (int cellZ = 0; cellZ < LINES.length; cellZ++) {
            String text = LINES[cellZ];
            for (int cellX = 0; cellX < text.length(); cellX++) {
                for (int row = 0; row < G07Font.GLYPH_HEIGHT; row++) {
                    for (int col = 0; col < G07Font.GLYPH_WIDTH; col++) {
                        if (G07Font.isLit(text.charAt(cellX), row, col)) {
                            return new int[] {CELL_BLOCKS * cellX + col, LAYER_Y + 1,
                                    CELL_BLOCKS * cellZ + row};
                        }
                    }
                }
            }
        }
        return new int[] {0, LAYER_Y + 1, 0};
    }
}
