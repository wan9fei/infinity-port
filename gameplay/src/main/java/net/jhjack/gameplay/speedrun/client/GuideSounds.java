package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Private cues. Ignore movement of the same target and changes to quantity alone. */
final class GuideSounds {
    private static int ping, cooldown;
    private GuideSounds() {}

    static void changed(Frame old, Frame next) {
        if (!ClientPreferences.sounds() || next.restricted() || next.current() == null) {
            ping = cooldown = 0;
            return;
        }
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.player.isSpectator()) return;
        var a = old.current();
        var b = next.current();
        if (a != null && !old.restricted() && next.completed() > old.completed()) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.35F, 0.44F));
            cooldown = 20;
        } else if (a == null || a.slot() != b.slot() || a.action() != b.action()
                || !a.subject().equals(b.subject()) || !a.target().equals(b.target())) {
            if (cooldown == 0)
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.55F, 0.22F));
            cooldown = 18;
            ping = 6;
        }
    }

    static void tick(Minecraft mc, Frame frame) {
        if (cooldown > 0) cooldown--;
        var step = frame.current();
        if (!ClientPreferences.sounds() || frame.restricted() || step == null || !step.located() || mc.level == null
                || mc.player == null || !mc.player.isAlive() || mc.player.isSpectator() || mc.gui.screen() != null
                || mc.gui.hud.isHidden() || mc.isPaused() || ping-- > 0) return;
        Vec3 target = new Vec3(step.x() + 0.5, step.y() + 0.5, step.z() + 0.5);
        if (CollectionHighlight.isEntity(step) && step.entityId() != 0) {
            var entity = mc.level.getEntity(step.entityId());
            if (entity == null || !CollectionHighlight.glow(entity)) return;
            target = entity.getBoundingBox().getCenter();
        } else if (CollectionHighlight.isBlock(step)) {
            if (CollectionHighlight.blockBox(mc.level, step) == null) return;
        } else return;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 diff = target.subtract(eye);
        double distance = diff.length();
        ping = Math.clamp(26 + (int) distance, 26, 62);
        if (distance < 1.8) return;
        // Retain azimuth at the far end of the survey without losing the cue to attenuation.
        Vec3 at = eye.add(diff.normalize().scale(Math.min(distance, 7.0)));
        float pitch = 1.25F - (float) Math.min(0.48, distance * 0.012);
        mc.level.playLocalSound(at.x, at.y, at.z, SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.PLAYERS, 0.55F, pitch, false);
    }
}
