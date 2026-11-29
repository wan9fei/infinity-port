package net.jhjack.infinity.world.special.g13;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for 20w14inf's G13 ({@code /warp llama}).
 *
 * <p>Two layers:
 *
 * <ol>
 *   <li>the coordinates/packing of {@link G13Rooms} (no Minecraft types);</li>
 *   <li>the shipped {@code data/infinity/structure/llama.nbt} read with a tiny read-only NBT parser:
 *       the room size the generator assumes, the spawn cell (air over carpet, ceiling above), and the
 *       documented contents (llama with a lime carpet, {@code RELAX!}/{@code ENJOY!} signs, sunset
 *       painting, lit nether portal, hidden book chest). This is what proves the hard-coded offsets
 *       in {@code G13LlamaGenerator} match the template this repository actually ships.</li>
 * </ol>
 *
 * <p>The template is optional for the suite: when the file is absent (e.g. a source jar without
 * resources) the template assertions are skipped via JUnit assumptions, while the coordinate tests
 * always run.
 */
class G13RoomsTest {

    private static final Path TEMPLATE = Path.of(
            "src", "main", "resources", "data", "infinity", "structure", "llama.nbt");

    /** Parsed {@code llama.nbt} root, or {@code null} when the file is not available. */
    private static Map<String, Object> template;

    @BeforeAll
    static void loadTemplate() throws IOException {
        Path path = TEMPLATE;
        if (!Files.exists(path)) {
            path = Path.of(System.getProperty("user.dir")).resolve(TEMPLATE);
        }
        assumeTrue(Files.exists(path), "llama.nbt not found at " + path.toAbsolutePath());
        try (InputStream raw = Files.newInputStream(path);
             InputStream gzip = new GZIPInputStream(raw);
             DataInputStream data = new DataInputStream(gzip)) {
            int type = data.readByte() & 0xFF;
            readName(data);
            template = compound(readPayload(data, type));
        }
    }

    // ---------------------------------------------------------------------------------------
    // Coordinates
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("a room fits inside one 16x16 chunk (x 8..15, z 6..15)")
    void roomFitsInOneChunk() {
        assertTrue(G13Rooms.fitsInOneChunk(), "the port moves the z origin so no room crosses a border");
        assertTrue(G13Rooms.isInsideRoom(8, 6), "first cell");
        assertTrue(G13Rooms.isInsideRoom(15, 15), "last cell");
        assertFalse(G13Rooms.isInsideRoom(7, 6));
        assertFalse(G13Rooms.isInsideRoom(8, 5));
        assertFalse(G13Rooms.isInsideRoom(16, 15));
        assertFalse(G13Rooms.isInsideRoom(8, 16));
        assertEquals(8, 16 - G13Rooms.TEMPLATE_SIZE_X);
        assertEquals(6, 16 - G13Rooms.TEMPLATE_SIZE_Z);
    }

    @Test
    @DisplayName("rooms are one per chunk with several layers of bedrock between them")
    void roomOriginsAndGaps() {
        assertEquals(8, G13Rooms.originX(0));
        assertEquals(6, G13Rooms.originZ(0));
        assertEquals(24, G13Rooms.originX(1));
        assertEquals(56, G13Rooms.originX(3));
        assertEquals(-24, G13Rooms.originX(-2));
        assertEquals(54, G13Rooms.originZ(3));
        assertEquals(-26, G13Rooms.originZ(-2));

        assertEquals(G13Rooms.GAP_X, G13Rooms.originX(1) - (G13Rooms.originX(0) + G13Rooms.TEMPLATE_SIZE_X));
        assertEquals(G13Rooms.GAP_Z, G13Rooms.originZ(1) - (G13Rooms.originZ(0) + G13Rooms.TEMPLATE_SIZE_Z));
        assertTrue(G13Rooms.GAP_X >= 3, "rooms are separated by several bedrock blocks in x");
        assertTrue(G13Rooms.GAP_Z >= 3, "rooms are separated by several bedrock blocks in z");
    }

    @Test
    @DisplayName("the bedrock fill covers the whole 0..255 1.16 world")
    void bedrockFillCoversTheWholeColumn() {
        assertEquals(0, G13Rooms.MIN_Y);
        assertEquals(256, G13Rooms.GEN_DEPTH);
        assertEquals(255, G13Rooms.BEDROCK_MAX_Y);
        assertTrue(G13Rooms.isBedrockY(0));
        assertTrue(G13Rooms.isBedrockY(255));
        assertFalse(G13Rooms.isBedrockY(-1));
        assertFalse(G13Rooms.isBedrockY(256));
        assertEquals(16 * 16 * 256, G13Rooms.BEDROCK_BLOCKS_PER_CHUNK);
        assertEquals(256, G13Dimension.HEIGHT);
        assertEquals(1.0F, G13Dimension.AMBIENT_LIGHT, "SpecialDimensionBase(level, type, 1.0F)");
    }

    @Test
    @DisplayName("the spawn is inside the (0,0) room, on its carpet, 2 blocks above the quartz floor")
    void spawnIsInsideTheFirstRoom() {
        assertEquals(10, G13Rooms.spawnX());
        assertEquals(66, G13Rooms.spawnY());
        assertEquals(11, G13Rooms.spawnZ());
        assertTrue(G13Rooms.isInsideRoom(G13Rooms.ROOM_LOCAL_X + G13Rooms.SPAWN_LOCAL_X,
                G13Rooms.ROOM_LOCAL_Z + G13Rooms.SPAWN_LOCAL_Z),
                "the spawn is inside the room's chunk-local footprint");
        assertEquals(G13Rooms.ROOM_ORIGIN_Y + 2, G13Rooms.spawnY());
        assertTrue(G13Rooms.isRoomFloorY(G13Rooms.spawnY() - 1) && G13Rooms.isRoomFloorY(G13Rooms.spawnY()));
        assertFalse(G13Rooms.isRoomFloorY(G13Rooms.ROOM_ORIGIN_Y + G13Rooms.TEMPLATE_SIZE_Y));
    }

    // ---------------------------------------------------------------------------------------
    // The shipped template
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("llama.nbt is the 8x5x10 room the generator assumes")
    void templateSizeMatchesTheConstants() {
        assumeTrue(template != null, "template not loaded");
        List<Object> size = list(template.get("size"));
        assertEquals(G13Rooms.TEMPLATE_SIZE_X, intAt(size, 0));
        assertEquals(G13Rooms.TEMPLATE_SIZE_Y, intAt(size, 1));
        assertEquals(G13Rooms.TEMPLATE_SIZE_Z, intAt(size, 2));
        assertNotNull(template.get("palette"));
        assertEquals(400, list(template.get("blocks")).size(), "one entry per template cell");
    }

    @Test
    @DisplayName("the spawn cell is air over the white carpet, with the quartz floor below and ceiling above")
    void spawnCellIsStandableInTheTemplate() {
        assumeTrue(template != null, "template not loaded");
        int x = G13Rooms.SPAWN_LOCAL_X;
        int z = G13Rooms.SPAWN_LOCAL_Z;
        assertEquals("minecraft:air", blockNameAt(x, 2, z), "feet/head air");
        assertEquals("minecraft:air", blockNameAt(x, 3, z));
        assertEquals("minecraft:white_carpet", blockNameAt(x, 1, z), "stands on the carpet");
        assertEquals("minecraft:smooth_quartz", blockNameAt(x, 0, z), "room floor");
        assertEquals("minecraft:smooth_quartz", blockNameAt(x, 4, z), "room ceiling");
    }

    @Test
    @DisplayName("the hidden chest holds 'A Book' by 'Developer' with the page 'Nothing to solve'")
    void hiddenChestHoldsTheBook() {
        assumeTrue(template != null, "template not loaded");
        Map<String, Object> chest = blockAt(7, 1, 0);
        assertNotNull(chest, "the chest is at (7, 1, 0), behind the wall");
        assertEquals("minecraft:chest", blockName(chest));
        Map<String, Object> nbt = compound(chest.get("nbt"));
        List<Object> items = list(nbt.get("Items"));
        assertEquals(1, items.size());
        Map<String, Object> item = compound(items.get(0));
        assertEquals("minecraft:written_book", item.get("id"));
        Map<String, Object> book = compound(item.get("tag"));
        assertEquals("A Book", book.get("title"));
        assertEquals("Developer", book.get("author"));
        List<Object> pages = list(book.get("pages"));
        assertTrue(((String) pages.get(0)).contains("Nothing to solve"), "page text: " + pages.get(0));
    }

    @Test
    @DisplayName("the two signs read RELAX! (red, warped) and ENJOY! (light blue, crimson)")
    void signsReadRelaxAndEnjoy() {
        assumeTrue(template != null, "template not loaded");
        Map<String, Object> relax = blockAt(4, 2, 8);
        assertNotNull(relax);
        assertEquals("minecraft:warped_wall_sign", blockName(relax));
        Map<String, Object> relaxNbt = compound(relax.get("nbt"));
        assertEquals("RELAX!", textOf(relaxNbt, "Text2"));
        assertEquals("red", relaxNbt.get("Color"));

        Map<String, Object> enjoy = blockAt(2, 2, 8);
        assertNotNull(enjoy);
        assertEquals("minecraft:crimson_wall_sign", blockName(enjoy));
        Map<String, Object> enjoyNbt = compound(enjoy.get("nbt"));
        assertEquals("ENJOY!", textOf(enjoyNbt, "Text2"));
        assertEquals("light_blue", enjoyNbt.get("Color"));
    }

    @Test
    @DisplayName("the room has the llama with a lime carpet, a sunset painting and a lit nether portal")
    void entitiesAndPortal() {
        assumeTrue(template != null, "template not loaded");

        Map<String, Object> llama = null;
        Map<String, Object> painting = null;
        for (Object entry : list(template.get("entities"))) {
            Map<String, Object> nbt = compound(compound(entry).get("nbt"));
            if ("minecraft:llama".equals(nbt.get("id"))) {
                llama = nbt;
            } else if ("minecraft:painting".equals(nbt.get("id"))) {
                painting = nbt;
            }
        }
        assertNotNull(llama, "the room always has a llama");
        Map<String, Object> decor = compound(llama.get("DecorItem"));
        assertEquals("minecraft:lime_carpet", decor.get("id"), "the llama wears a lime (yellow-green) carpet");
        assertEquals(1, ((Number) decor.get("Count")).intValue());

        assertNotNull(painting, "the room always has a painting");
        assertEquals("minecraft:sunset", painting.get("Motive"));

        assertEquals(6, countBlocks("minecraft:nether_portal"), "a lit 2x3 nether portal");
        assertEquals(10, countBlocks("minecraft:obsidian"), "its obsidian frame");
        assertEquals(4, countBlocks("minecraft:bedrock"), "bedrock under the portal");
        assertEquals(12, countBlocks("minecraft:glowstone"), "glowstone light strips");
        assertEquals(24, countBlocks("minecraft:white_carpet"), "carpet rows");
        assertEquals(4, countBlocks("minecraft:birch_fence"), "the birch fence pen");
    }

    // ---------------------------------------------------------------------------------------
    // Minimal read-only NBT parser (gz + big-endian, enough for a structure template)
    // ---------------------------------------------------------------------------------------

    private static Object readPayload(DataInputStream in, int type) throws IOException {
        return switch (type) {
            case 1 -> in.readByte();
            case 2 -> in.readShort();
            case 3 -> in.readInt();
            case 4 -> in.readLong();
            case 5 -> in.readFloat();
            case 6 -> in.readDouble();
            case 7 -> {
                int length = in.readInt();
                byte[] bytes = new byte[length];
                in.readFully(bytes);
                yield bytes;
            }
            case 8 -> in.readUTF();
            case 9 -> {
                int itemType = in.readByte() & 0xFF;
                int length = in.readInt();
                List<Object> values = new ArrayList<>(length);
                for (int i = 0; i < length; i++) {
                    values.add(readPayload(in, itemType));
                }
                yield values;
            }
            case 10 -> {
                Map<String, Object> values = new LinkedHashMap<>();
                while (true) {
                    int childType = in.readByte() & 0xFF;
                    if (childType == 0) {
                        yield values;
                    }
                    String name = readName(in);
                    values.put(name, readPayload(in, childType));
                }
            }
            case 11 -> {
                int length = in.readInt();
                int[] values = new int[length];
                for (int i = 0; i < length; i++) {
                    values[i] = in.readInt();
                }
                yield values;
            }
            case 12 -> {
                int length = in.readInt();
                long[] values = new long[length];
                for (int i = 0; i < length; i++) {
                    values[i] = in.readLong();
                }
                yield values;
            }
            default -> throw new IOException("unsupported NBT tag " + type);
        };
    }

    private static String readName(DataInputStream in) throws IOException {
        return in.readUTF();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> compound(Object tag) {
        return (Map<String, Object>) tag;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object tag) {
        return (List<Object>) tag;
    }

    private static int intAt(List<Object> values, int index) {
        return ((Number) values.get(index)).intValue();
    }

    private static String blockName(Map<String, Object> block) {
        List<Object> palette = list(template.get("palette"));
        int state = ((Number) block.get("state")).intValue();
        return (String) compound(palette.get(state)).get("Name");
    }

    private static String blockNameAt(int x, int y, int z) {
        Map<String, Object> block = blockAt(x, y, z);
        assertNotNull(block, "no template cell at " + x + "," + y + "," + z);
        return blockName(block);
    }

    private static Map<String, Object> blockAt(int x, int y, int z) {
        for (Object entry : list(template.get("blocks"))) {
            Map<String, Object> block = compound(entry);
            List<Object> pos = list(block.get("pos"));
            if (intAt(pos, 0) == x && intAt(pos, 1) == y && intAt(pos, 2) == z) {
                return block;
            }
        }
        return null;
    }

    private static int countBlocks(String name) {
        List<Object> palette = list(template.get("palette"));
        int count = 0;
        for (Object entry : list(template.get("blocks"))) {
            int state = ((Number) compound(entry).get("state")).intValue();
            if (name.equals(compound(palette.get(state)).get("Name"))) {
                count++;
            }
        }
        return count;
    }

    /** The plain text of a 1.16 sign line stored as a JSON component string. */
    private static String textOf(Map<String, Object> signNbt, String key) {
        String json = (String) signNbt.get(key);
        assertNotNull(json, "missing sign key " + key);
        // {"text":"RELAX!"}
        int start = json.indexOf("\"text\"");
        int colon = json.indexOf(':', start);
        int open = json.indexOf('"', colon);
        int close = json.indexOf('"', open + 1);
        return json.substring(open + 1, close);
    }
}
