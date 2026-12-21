package net.jhjack.gameplay.bingo;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** Fallback map pixels for Bingo's server-side map renderer. The client tooltips use live ItemStacks. */
public final class InfinityMapIcons {
    private static final String OWN = "/assets/infinity/textures/";
    private static final String BINGO = "/yet-another-minecraft-bingo/images/";
    private static final Map<String, String> RESOURCES = Map.of(
            "infinity:ant", OWN + "block/ant_front.png",
            "infinity:book_box", OWN + "block/book_box_b.png",
            "infinity:cursor", OWN + "block/cursor.png",
            "infinity:fine_item", OWN + "item/fine_item.png",
            "infinity:footprint", OWN + "item/footprint.png",
            "infinity:zone", BINGO + "barrier.png",
            "infinity:netherite_stairs", BINGO + "netherite_block.png");
    private static final Map<String, byte[]> CACHE = new ConcurrentHashMap<>();

    private InfinityMapIcons() {}

    public static InputStream fallback(String id) {
        if (id == null || !RESOURCES.containsKey(id)) return null;
        byte[] png = CACHE.computeIfAbsent(id, InfinityMapIcons::render);
        return png == null ? null : new ByteArrayInputStream(png);
    }

    private static byte[] render(String id) {
        try {
            BufferedImage image = read(RESOURCES.get(id));
            if (image == null) return null;
            BufferedImage stairs = id.equals("infinity:netherite_stairs")
                    ? read(BINGO + "polished_blackstone_brick_stairs.png") : null;
            // Sample the first square frame of the animated cursor. For the custom
            // stair combine the netherite material with Bingo's stair silhouette.
            int side = Math.min(image.getWidth(), image.getHeight());
            BufferedImage out = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int pixel = image.getRGB((x * 2 + 1) * side / 32, (y * 2 + 1) * side / 32);
                if (stairs != null) {
                    int edge = stairs.getRGB(x * stairs.getWidth() / 16, y * stairs.getHeight() / 16);
                    if ((edge >>> 24) == 0) continue;
                    if ((pixel >>> 24) == 0) pixel = edge;
                }
                out.setRGB(x, y, pixel);
            }
            var data = new ByteArrayOutputStream();
            try (var memory = new MemoryCacheImageOutputStream(data)) {
                if (!ImageIO.write(out, "png", memory)) return null;
            }
            return data.toByteArray();
        } catch (IOException invalid) {
            return null;
        }
    }

    private static BufferedImage read(String path) throws IOException {
        try (InputStream input = InfinityMapIcons.class.getResourceAsStream(path)) {
            if (input == null) return null;
            // ImageIO owns the image stream on success.
            return ImageIO.read(new MemoryCacheImageInputStream(input));
        }
    }
}
