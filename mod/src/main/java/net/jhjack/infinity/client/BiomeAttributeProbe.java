package net.jhjack.infinity.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;

/**
 * Debug probe for the "client does not consume runtime-registered biome attributes" issue (P0).
 *
 * <p>The server-side data is correct (see {@code RandomBiomeFactory#attributes} and
 * {@code 15-randomness-gaps.md}), but a {@code /fillbiome} A/B between two {@code _generated} biomes
 * showed no frame difference while a vanilla biome did change the fog. This probe answers the first
 * question of the diagnosis from the log alone: does the <b>client-side biome object</b> carry the
 * attributes at all?
 *
 * <p>Enable with {@code -Dinfinity.debug.biomeAttributes=true} (off by default, logs once per 100
 * client ticks). If {@code attrs>0} but the screen still does not change, the problem is in the
 * environment-attribute layer/sampler snapshot, not in the payload; if {@code attrs=0}, the biome
 * registration path lost them.
 */
@Environment(EnvType.CLIENT)
public final class BiomeAttributeProbe {

    private static final boolean ENABLED =
            Boolean.getBoolean("infinity.debug.biomeAttributes");
    private static final int PERIOD = 100;
    private static int ticks;

    private BiomeAttributeProbe() {}

    /** Called from {@code InfinityClient#onClientTick} on the client thread. */
    public static void tick(Minecraft client) {
        if (!ENABLED) {
            return;
        }
        if (++ticks % PERIOD != 0 || client.level == null || client.player == null) {
            return;
        }
        BlockPos pos = client.player.blockPosition();
        Biome biome = client.level.getBiome(pos).value();
        var attributes = biome.getAttributes();
        boolean fog = attributes.contains(EnvironmentAttributes.FOG_COLOR);
        boolean sky = attributes.contains(EnvironmentAttributes.SKY_COLOR);
        boolean particles = attributes.contains(EnvironmentAttributes.AMBIENT_PARTICLES);
        boolean sounds = attributes.contains(EnvironmentAttributes.AMBIENT_SOUNDS);
        String key = client.level.getBiome(pos).unwrapKey()
                .map(resourceKey -> resourceKey.identifier().toString()).orElse("?");
        Object fogValue = fog ? attributes.get(EnvironmentAttributes.FOG_COLOR) : null;
        InfinityMod.LOGGER.info(
                "[probe] biome={} water=#{} attrs={} fog={} sky={} particles={} sounds={} fogValue={}",
                key, Integer.toHexString(biome.getWaterColor()), attributes.keySet().size(),
                fog, sky, particles, sounds, fogValue);
    }
}
