package net.jhjack.gameplay.speedrun.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Shared by the compact Bingo HUD, its expanded card and the speedrun menu. */
public final class CardCorners {
    private CardCorners() {}

    public static void draw(GuiGraphicsExtractor g, int x, int y, int width, int height, boolean teamBorder) {
        draw(g, x, y, width, height, teamBorder, false);
    }

    public static void draw(GuiGraphicsExtractor g, int x, int y, int width, int height,
            boolean teamBorder, boolean numbered) {
        paint(g::fill, x, y, width, height, teamBorder, numbered);
    }

    @FunctionalInterface
    interface Fill {
        void rect(int left, int top, int right, int bottom, int color);
    }

    static void paint(Fill fill, int x, int y, int width, int height, boolean teamBorder, boolean numbered) {
        // Each team colour occupies two pixels of the tile rim. Stay inside
        // them and shorten the brackets to leave item decorations readable.
        int inset = teamBorder ? 2 : 0;
        int arm = teamBorder ? 4 : Math.clamp(Math.min(width, height) / 3, 4, 8);
        int left = x + inset, right = x + width - inset;
        int top = y + inset, bottom = y + height - inset;
        if (!teamBorder) {
            brackets(fill, left, top, right, bottom, arm + 1, 0xFF543715, !numbered);
            left++;
            top++;
            right--;
            bottom--;
        }
        brackets(fill, left, top, right, bottom, arm, 0xFFFFE644, !numbered);
        // The stack count and its shadow reach the penultimate pixel. Use
        // the last pixel only when another team's outline isn't already there.
        if (numbered && !teamBorder) {
            fill.rect(right + 1 - arm, bottom, right + 1, bottom + 1, 0xFFFFE644);
            fill.rect(right, bottom + 1 - arm, right + 1, bottom, 0xFFFFE644);
        }
    }

    private static void brackets(Fill fill, int left, int top, int right, int bottom,
            int arm, int color, boolean lowerRight) {
        fill.rect(left, top, left + arm, top + 1, color);
        fill.rect(right - arm, top, right, top + 1, color);
        fill.rect(left, bottom - 1, left + arm, bottom, color);
        fill.rect(left, top + 1, left + 1, top + arm, color);
        fill.rect(right - 1, top + 1, right, top + arm, color);
        fill.rect(left, bottom - arm, left + 1, bottom - 1, color);
        if (lowerRight) {
            fill.rect(right - arm, bottom - 1, right, bottom, color);
            fill.rect(right - 1, bottom - arm, right, bottom - 1, color);
        }
    }
}
