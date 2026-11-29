package net.jhjack.infinity.content;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pure-Java implementation of the 20w14infinity {@code book_box} ("Box of Infinite Books")
 * content generator, extracted from {@code BookBoxBlock#use} so it can be unit-tested without
 * bootstrapping Minecraft.
 *
 * <p>Original reference (1.16 snapshot, deobfuscated):
 * {@code reference/20w14-deobf/net/minecraft/world/level/block/BookBoxBlock.java:37-92}.
 * The algorithm is reproduced literally:
 *
 * <ul>
 *   <li>the column index {@code j} is derived from the block position <b>and</b> its horizontal
 *       facing; only {@code 0 < j < 15} produces a book,
 *   <li>the title is {@code chunkX/chunkZ/k/j/y},
 *   <li>16 pages of 128 characters from {@code " ,.abcdefghijklmnopqrstuvwxyz"} (29 chars),
 *   <li>each character is {@code floorMod(r1.nextInt() + r2.nextInt() - r3.nextInt(), 29)} with
 *       {@code Random(chunkX)}, {@code Random(chunkZ)} and
 *       {@code Random((j << 8) + (y << 4) + k)}.
 * </ul>
 *
 * <p>Everything here is deterministic: the same block position and facing always produce the exact
 * same book, which is the property M6a's acceptance test relies on.
 */
public final class BookBoxContent {

    /** The 29 characters the book pages are built from, in the original order. */
    public static final String ALPHABET = " ,.abcdefghijklmnopqrstuvwxyz";

    /** {@code ALPHABET.length()}, kept as a named constant because it is baked into the seed math. */
    public static final int ALPHABET_SIZE = 29;

    public static final int PAGE_COUNT = 16;
    public static final int PAGE_LENGTH = 128;

    /** {@code ChatFormatting.OBFUSCATED + "Universe itself"} (section sign, then {@code k}). */
    public static final String AUTHOR = "\u00a7kUniverse itself";

    /** Horizontal facing, mirroring {@link net.minecraft.world.level.block.HorizontalDirectionalBlock}. */
    public enum Facing {
        NORTH,
        SOUTH,
        EAST,
        WEST
    }

    private BookBoxContent() {}

    /**
     * Column index inside the 16-wide "book grid".
     *
     * <p>Note the literal Java precedence of the original: {@code 15 - x & 15} parses as
     * {@code (15 - x) & 15}.
     */
    public static int j(Facing facing, int x, int z) {
        return switch (facing) {
            case NORTH -> (15 - x) & 15;
            case SOUTH -> x & 15;
            case EAST -> (15 - z) & 15;
            case WEST -> z & 15;
        };
    }

    /** Row index: 0 = north, 1 = east, 2 = south, 3 = west (the original's {@code k}). */
    public static int k(Facing facing) {
        return switch (facing) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
        };
    }

    /** Books are only produced for the 14 inner columns; the two borders return {@code FAIL}. */
    public static boolean producesBook(int j) {
        return j > 0 && j < 15;
    }

    /** {@code chunkX/chunkZ/k/j/y}, exactly the original title. */
    public static String title(int chunkX, int chunkZ, int k, int j, int y) {
        return chunkX + "/" + chunkZ + "/" + k + "/" + j + "/" + y;
    }

    /** Builds the 16 raw page strings (no JSON, no chat components). */
    public static List<String> pages(int chunkX, int chunkZ, int j, int y, int k) {
        Random first = new Random(chunkX);
        Random second = new Random(chunkZ);
        // Int arithmetic on purpose: the original widens the (possibly overflowing) int sum.
        Random third = new Random((j << 8) + (y << 4) + k);

        List<String> pages = new ArrayList<>(PAGE_COUNT);
        for (int page = 0; page < PAGE_COUNT; page++) {
            StringBuilder line = new StringBuilder(PAGE_LENGTH);
            for (int i = 0; i < PAGE_LENGTH; i++) {
                int index = Math.floorMod(first.nextInt() + second.nextInt() - third.nextInt(),
                        ALPHABET_SIZE);
                line.append(ALPHABET.charAt(index));
            }
            pages.add(line.toString());
        }
        return List.copyOf(pages);
    }

    /**
     * Convenience wrapper for a full generation request: returns {@code null} when the block would
     * not produce a book ({@code j} outside {@code 1..14}).
     */
    public static Book book(Facing facing, int x, int y, int z) {
        int j = j(facing, x, z);
        if (!producesBook(j)) {
            return null;
        }
        int k = k(facing);
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        return new Book(title(chunkX, chunkZ, k, j, y), AUTHOR, pages(chunkX, chunkZ, j, y, k));
    }

    /** Plain value object used by tests and {@link BookBoxBlock}. */
    public record Book(String title, String author, List<String> pages) {}
}
