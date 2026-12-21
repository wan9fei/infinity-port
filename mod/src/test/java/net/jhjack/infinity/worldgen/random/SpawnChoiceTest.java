package net.jhjack.infinity.worldgen.random;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static net.minecraft.world.entity.MobCategory.CREATURE;
import static net.minecraft.world.entity.MobCategory.MONSTER;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class SpawnChoiceTest {
    private final SpawnChoice<Object> choice = new SpawnChoice<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(0, 19, -128);
    private final Object tables = new Object();
    private final Object manager = new Object();

    private void draw() {
        choice.remember(manager, 25, MONSTER, cursor, tables);
    }

    private Object take() {
        return choice.take(manager, 25, MONSTER, cursor);
    }

    @Test
    void onlyTheFirstProbeCanConsumeALookup() {
        assertNull(take());
        draw();
        assertSame(tables, take());
        assertNull(take());
        draw();
        choice.clear();
        assertNull(take());
    }

    @Test
    void changingPositionWithinAPackRequiresANewLookup() {
        draw();
        cursor.set(1, 19, -128);
        assertNull(take());
        cursor.set(0, 19, -128);
        assertNull(take());
        draw();
        assertNull(choice.take(manager, 25, MONSTER, cursor.immutable()));
        assertNull(take());
    }

    @Test
    void unrelatedMobsTicksAndLevelsCannotReuseTheResult() {
        draw();
        assertNull(choice.take(manager, 25, CREATURE, cursor));
        draw();
        assertNull(choice.take(manager, 26, MONSTER, cursor));
        draw();
        assertNull(choice.take(new Object(), 25, MONSTER, cursor));
        assertNull(take());
    }
}
