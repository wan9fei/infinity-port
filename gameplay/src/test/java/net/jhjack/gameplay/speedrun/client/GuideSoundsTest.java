package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.VanillaTestItems;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GuideSoundsTest {
    @Test void aLocatedClickUsesTheMonoSoundAtItsWorldPosition() {
        VanillaTestItems.bootstrap();
        var target = new Vec3(-123.5, 71.25, 305.125);
        var click = GuideSounds.click(target);
        assertEquals(SoundEvents.UI_STONECUTTER_SELECT_RECIPE.location(), click.getIdentifier());
        assertEquals(SoundSource.UI, click.getSource());
        assertFalse(click.isRelative());
        assertFalse(click.isLooping());
        assertEquals(SoundInstance.Attenuation.NONE, click.getAttenuation());
        assertEquals(target, new Vec3(click.getX(), click.getY(), click.getZ()));

        var unlocated = GuideSounds.click(null);
        assertEquals(SoundEvents.UI_BUTTON_CLICK.value().location(), unlocated.getIdentifier());
        assertTrue(unlocated.isRelative());
    }

    @Test void changesToPositionOrQuantityDoNotReplayTheClick() {
        var a = new Step(1, "bread", Action.PICK_UP, "wheat", "wheat", 3, "", true, 1, 64, 3, 7);
        var b = new Step(1, "bread", Action.PICK_UP, "wheat", "wheat", 2, "", true, 2, 65, 2, 7);
        var c = new Step(1, "bread", Action.CRAFT, "crafting_table", "bread", 1, "", false, 0, 0, 0);
        assertTrue(GuideSounds.switched(null, a));
        assertFalse(GuideSounds.switched(a, b));
        assertTrue(GuideSounds.switched(b, c));
    }
}
