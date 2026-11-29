package net.jhjack.infinity.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Data-route smoke test: the exact {@code EnvironmentAttributeMap} calls
 * {@code DimensionTypeFactory#createRandom} makes really store the sky colour, and the attribute is
 * {@code syncable} (so it reaches the client through {@code DimensionType.NETWORK_CODEC}, the codec
 * {@code DimensionTypeAddPayload} / the vanilla login sync use).
 *
 * <p>This is the only test of this change that needs Minecraft bootstrapped; the formula itself is
 * covered by the pure {@code SkyColorTest}.
 */
class SkyAttributeTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @Test
    @DisplayName("Builder.set(SKY_COLOR, Vector3f) stores the colour and applyModifier returns it")
    void mapStoresTheSkyColour() {
        EnvironmentAttributeMap map = EnvironmentAttributeMap.builder()
                .set(EnvironmentAttributes.SKY_COLOR, new Vector3f(0.4f, 0.7f, 0.2f))
                .build();
        assertTrue(map.contains(EnvironmentAttributes.SKY_COLOR), "entry present");
        Vector3fc value = map.applyModifier(
                EnvironmentAttributes.SKY_COLOR, EnvironmentAttributes.SKY_COLOR.defaultValue());
        assertEquals(0.4f, value.x(), 1.0e-6f);
        assertEquals(0.7f, value.y(), 1.0e-6f);
        assertEquals(0.2f, value.z(), 1.0e-6f);
    }

    @Test
    @DisplayName("SKY_COLOR is syncable, so the dimension attribute reaches the client")
    void skyColourIsSyncable() {
        assertTrue(EnvironmentAttributes.SKY_COLOR.isSyncable());
    }

    @Test
    @DisplayName("NETWORK_CODEC round-trips the colour as #rrggbb (8-bit, so 1/255 tolerance)")
    void networkCodecRoundTripsTheColour() {
        EnvironmentAttributeMap map = EnvironmentAttributeMap.builder()
                .set(EnvironmentAttributes.SKY_COLOR, new Vector3f(0.4f, 0.7f, 0.2f))
                .build();
        Tag encoded = EnvironmentAttributeMap.NETWORK_CODEC
                .encodeStart(NbtOps.INSTANCE, map)
                .getOrThrow(message -> new IllegalStateException(message));
        assertTrue(encoded.toString().contains("#66b233"), "encoded as RGB24: " + encoded);
        EnvironmentAttributeMap decoded = EnvironmentAttributeMap.NETWORK_CODEC
                .parse(NbtOps.INSTANCE, encoded)
                .getOrThrow(message -> new IllegalStateException(message));
        Vector3fc value = decoded.applyModifier(
                EnvironmentAttributes.SKY_COLOR, EnvironmentAttributes.SKY_COLOR.defaultValue());
        assertEquals(0.4f, value.x(), 1.0f / 255.0f);
        assertEquals(0.7f, value.y(), 1.0f / 255.0f);
        assertEquals(0.2f, value.z(), 1.0f / 255.0f);
    }
}
