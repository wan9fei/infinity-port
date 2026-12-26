package net.jhjack.gameplay.tutorial.client;

import static org.junit.jupiter.api.Assertions.*;

import java.io.DataInputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;

final class GuidePagesTest {
    @Test void screenshotCropsAndBothCalloutsFitTheShippedPngs() throws IOException {
        for (var page : GuidePages.ALL) {
            String path = "/assets/infinity_gameplay/textures/guide/" + page.picture() + ".png";
            try (var in = new DataInputStream(java.util.Objects.requireNonNull(
                    getClass().getResourceAsStream(path), path))) {
                assertEquals(0x89504e470d0a1a0aL, in.readLong());
                in.skipNBytes(8);
                assertEquals(page.width(), in.readInt(), path);
                assertEquals(page.height(), in.readInt(), path);
            }
            assertTrue(page.u() >= 0 && page.v() >= 0);
            assertTrue(page.u() + page.w() <= page.width());
            assertTrue(page.v() + page.h() <= page.height());
            for (var mark : new GuidePages.Mark[]{page.first(), page.second()}) {
                assertTrue(mark.x() >= page.u() && mark.y() >= page.v());
                assertTrue(mark.x() + mark.w() <= page.u() + page.w(), path);
                assertTrue(mark.y() + mark.h() <= page.v() + page.h(), path);
            }
        }
    }

    @Test void compactLayoutKeepsCommandsAndClosingPunctuationTogether() {
        var lines = GuidePages.wrap("至少三队时，/relay switch 可让本队单独换棒，每回合一次。", 15, String::length);
        assertTrue(lines.stream().anyMatch(line -> line.contains("/relay switch")));
        assertTrue(lines.stream().noneMatch(line -> line.startsWith("，") || line.startsWith("。")));
    }

    @Test void shortReadEndsWithPlayableLesson() {
        int count = 0;
        for (var page : GuidePages.ALL)
            count += page.first().text().length() + page.second().text().length() + page.tip().length();
        assertTrue(count < 1150, "keep the walkthrough short, current length " + count);
        assertTrue(GuidePages.ALL.getLast().tip().contains("/tutorial"));
    }
}
