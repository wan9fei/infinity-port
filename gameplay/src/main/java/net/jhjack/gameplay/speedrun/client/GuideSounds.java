package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Private cues. Ignore movement of the same target and changes to quantity alone. */
final class GuideSounds {
    private static final float PITCH = 1.55F, VOLUME = 0.22F;
    private static int cooldown;
    private GuideSounds() {}

    static void changed(Frame old, Frame next) {
        if (!ClientPreferences.sounds() || next.restricted() || next.watching() || next.current() == null) {
            cooldown = 0;
            return;
        }
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()) return;
        var a = old.restricted() || old.watching() ? null : old.current();
        var b = next.current();
        if (a != null && next.completed() > old.completed()) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.35F, 0.44F));
            cooldown = 20;
        } else if (cooldown == 0 && switched(a, b)) {
            // Older servers send only the entity's block. The tick fallback has not run yet.
            var target = b.entityId() == 0 && CollectionHighlight.isEntity(b)
                    ? new Vec3(b.x() + 0.5, b.y() + 0.5, b.z() + 0.5)
                    : CollectionHighlight.position(mc.level, b, 1.0F);
            mc.getSoundManager().play(click(target));
            cooldown = 18;
        }
    }

    static boolean switched(@Nullable Step a, Step b) {
        return a == null || a.slot() != b.slot() || a.action() != b.action()
                || !a.subject().equals(b.subject()) || !a.target().equals(b.target());
    }

    static SimpleSoundInstance click(@Nullable Vec3 target) {
        if (target == null) return SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), PITCH, VOLUME);
        // Vanilla's UI button uses click_stereo. The stonecutter selects the mono click
        // without a subtitle. Keep its world direction and a constant UI volume at any range.
        return new SimpleSoundInstance(SoundEvents.UI_STONECUTTER_SELECT_RECIPE.location(), SoundSource.UI,
                VOLUME, PITCH, SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE,
                target.x, target.y, target.z, false);
    }

    static void tick(Minecraft mc, Frame frame) {
        if (cooldown > 0) cooldown--;
    }
}
