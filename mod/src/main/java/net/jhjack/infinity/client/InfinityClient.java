package net.jhjack.infinity.client;

import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.jhjack.infinity.server.WaterDiscovery;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.content.InfinityPortalEntity;
import net.jhjack.infinity.content.ModBlocks;
import net.jhjack.infinity.registry.BiomeAddPayload;
import net.jhjack.infinity.registry.DimensionTypeAddPayload;
import net.jhjack.infinity.registry.RegistryBridge;
import net.jhjack.infinity.worldgen.RandomBiomeFactory;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * Client half of the dimension system.
 *
 * <p>Two jobs:
 *
 * <ol>
 *   <li>Receive {@link DimensionTypeAddPayload} and inject the type into the client's own
 *       {@code Registry<DimensionType>} - the very registry instance the client later resolves
 *       {@code CommonPlayerSpawnInfo.dimensionType()} against. {@code DimensionType.STREAM_CODEC}
 *       is {@code ByteBufCodecs.holderRegistry(Registries.DIMENSION_TYPE)}, i.e. a VarInt id, so
 *       the client's numeric id must match the server's. That is exactly what
 *       {@code payload.expectedId()} is checked against.</li>
 *   <li>Log which {@code DimensionType} the client actually resolved whenever the level changes.
 *       That is what makes "did the client really learn the custom type?" answerable from a log
 *       file alone (and it is the G2/G3 evidence collector).</li>
 * </ol>
 */
@Environment(EnvType.CLIENT)
public final class InfinityClient implements ClientModInitializer {

    private static ResourceKey<Level> lastDimension;
    private static boolean reportedMismatch;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(WaterDiscovery.Notice.TYPE, (notice, ctx) -> WaterDiscovery.accept(notice));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> WaterDiscovery.disconnect());
        ClientPlayNetworking.registerGlobalReceiver(DimensionTypeAddPayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            try {
                register(client, payload);
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[client] failed to register DimensionType {} from payload",
                        payload.key(), t);
            }
        });
        InfinityMod.LOGGER.info("[client] global receiver registered for {}",
                DimensionTypeAddPayload.TYPE.id());

        // M4a: the generated biomes of a dimension created while this client is online. Vanilla's
        // login sync already ships every biome that existed at connect time (BIOME is synchronised),
        // so this only fires for hot-created dimensions.
        ClientPlayNetworking.registerGlobalReceiver(BiomeAddPayload.TYPE, (payload, context) -> {
            try {
                registerBiome(context.client(), payload);
            } catch (Throwable t) {
                InfinityMod.LOGGER.error("[client] failed to register biome {} from payload",
                        payload.key(), t);
            }
        });
        InfinityMod.LOGGER.info("[client] global receiver registered for {}", BiomeAddPayload.TYPE.id());

        ClientTickEvents.END_CLIENT_TICK.register(InfinityClient::onClientTick);
        // Debug-only frame/memory stream: -Dinfinity.debug.client=true. The handler is a single
        // boolean check when the property is absent, and every probe inside it is defensive.
        ClientDiagnostics.start();
        ClientTickEvents.END_CLIENT_TICK.register(ClientDiagnostics::onClientTick);

        // M5a: per-dimension sun/moon size + tint. The cache must exist before the first sky frame,
        // which can happen before the first client tick after a quickPlay join.
        ClientSpecCache.init();

        // M3: the 20w14 portal texture is greyscale and tinted by the dimension id stored in the
        // block entity. 0xRRGGBB = the low 24 bits, exactly like Vec3.fromRGB24 in the original.
        BlockColorRegistry.register(List.of(new BlockTintSource() {
            private static final int WHITE = 0xFFFFFFFF;

            @Override
            public int color(BlockState state) {
                return WHITE;
            }

            @Override
            public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
                if (level.getBlockEntity(pos) instanceof InfinityPortalEntity portal
                        && portal.getDimensionId() != 0) {
                    return 0xFF000000 | (portal.getDimensionId() & 0xFFFFFF);
                }
                return WHITE;
            }
        }), ModBlocks.NEITHER_PORTAL);
        InfinityMod.LOGGER.info("[client] registered block tint source for {}",
                ModBlocks.NEITHER_PORTAL_KEY.identifier());
    }

    private static void register(Minecraft client, DimensionTypeAddPayload payload) {
        RegistryAccess access = registryAccess(client);
        if (access == null) {
            InfinityMod.LOGGER.error(
                    "[client] no registry access yet (level={}), dropping payload for {}",
                    client.level, payload.key());
            return;
        }

        Registry<DimensionType> registry = access.lookupOrThrow(Registries.DIMENSION_TYPE);
        ResourceKey<DimensionType> key = ResourceKey.create(Registries.DIMENSION_TYPE, payload.key());

        InfinityMod.LOGGER.info(
                "[client] payload received: key={} expectedId={} registrySize(before)={} contains={}",
                payload.key(), payload.expectedId(), registry.size(), registry.containsKey(key));

        if (registry.containsKey(key)) {
            Holder.Reference<DimensionType> existing = registry.getOrThrow(key);
            int localId = registry.getId(existing.value());
            InfinityMod.LOGGER.info("[client] already registered, localId={} (expected {})",
                    localId, payload.expectedId());
            checkId(client, payload.key(), localId, payload.expectedId());
            return;
        }

        CompoundTag nbt = payload.typeNbt();
        DimensionType type = DimensionType.NETWORK_CODEC
                .parse(access.createSerializationContext(NbtOps.INSTANCE), nbt)
                .getOrThrow(message -> new IllegalStateException(
                        "[infinity] NETWORK_CODEC parse failed for " + payload.key() + ": " + message));

        Holder.Reference<DimensionType> holder = RegistryBridge.register(registry, key, type);
        int localId = registry.getId(holder.value());

        InfinityMod.LOGGER.info(
                "[client] DIMENSION_TYPE size(after)={} localId={} expectedId={} bound={} "
                        + "skybox={} ambientLight={} skyLight={} ceiling={}",
                registry.size(), localId, payload.expectedId(), holder.isBound(),
                type.skybox(), type.ambientLight(), type.hasSkyLight(), type.hasCeiling());

        checkId(client, payload.key(), localId, payload.expectedId());
    }

    /**
     * Rebuilds one {@code _generated:<id>} biome locally and injects it into the client's biome
     * registry.
     *
     * <p>The payload deliberately carries no biome data: {@link RandomBiomeFactory#create(int)} is a
     * pure function of the 1.16 biome id, so both sides construct byte-identical biomes from the same
     * number and there is nothing to desync. What must <b>not</b> drift is the numeric registry id —
     * chunk biome palettes are raw ids — hence the check against {@code expectedId}.
     */
    private static void registerBiome(Minecraft client, BiomeAddPayload payload) {
        RegistryAccess access = registryAccess(client);
        if (access == null) {
            InfinityMod.LOGGER.error("[client] no registry access yet (level={}), dropping biome {}",
                    client.level, payload.key());
            return;
        }
        Registry<net.minecraft.world.level.biome.Biome> registry =
                access.lookupOrThrow(Registries.BIOME);
        ResourceKey<net.minecraft.world.level.biome.Biome> key =
                ResourceKey.create(Registries.BIOME, payload.key());

        if (registry.containsKey(key)) {
            Holder.Reference<net.minecraft.world.level.biome.Biome> existing = registry.getOrThrow(key);
            int localId = registry.getId(existing.value());
            InfinityMod.LOGGER.info("[client] biome {} already registered, localId={} (expected {})",
                    payload.key(), localId, payload.expectedId());
            checkBiomeId(client, payload, localId);
            return;
        }

        net.minecraft.world.level.biome.Biome biome = RandomBiomeFactory.create(payload.oldId());
        Holder.Reference<net.minecraft.world.level.biome.Biome> holder =
                RegistryBridge.register(registry, key, biome);
        int localId = registry.getId(holder.value());

        InfinityMod.LOGGER.info(
                "[client] BIOME size(after)={} localId={} expectedId={} bound={} temp={} wet={} water=#{}",
                registry.size(), localId, payload.expectedId(), holder.isBound(),
                biome.getBaseTemperature(), biome.hasPrecipitation(),
                Integer.toHexString(biome.getWaterColor()));

        checkBiomeId(client, payload, localId);
    }

    /**
     * Same invariant as {@link #checkId} for dimension types: a biome id divergence would make every
     * chunk palette read the wrong biome, so it is reported as an error, never thrown.
     */
    private static void checkBiomeId(Minecraft client, BiomeAddPayload payload, int localId) {
        if (localId == payload.expectedId()) {
            InfinityMod.LOGGER.info("[client] biome registry id check OK: {} -> {}",
                    payload.key(), localId);
            return;
        }
        InfinityMod.LOGGER.error(
                "[client] BIOME REGISTRY ID MISMATCH for {}: local={} expected={} — chunk biome "
                        + "palettes will read the wrong biome",
                payload.key(), localId, payload.expectedId());
        if (client.player != null) {
            client.player.sendSystemMessage(
                    Component.literal("[infinity] biome id mismatch for " + payload.key()
                                    + " (local " + localId + ", server " + payload.expectedId() + ")")
                            .withStyle(ChatFormatting.RED));
        }
    }

    /**
     * The invariant that makes {@code holderRegistry} codecs safe: the numeric id on both sides must
     * agree. A mismatch means the server and client registry orders diverged, which would crash the
     * next {@code ClientboundRespawnPacket}, so it is reported as loudly as possible.
     */
    private static void checkId(Minecraft client, net.minecraft.resources.Identifier key,
                                int localId, int expectedId) {
        if (localId == expectedId) {
            InfinityMod.LOGGER.info("[client] registry id check OK: {} -> {}", key, localId);
            return;
        }
        reportedMismatch = true;
        InfinityMod.LOGGER.error(
                "[client] REGISTRY ID MISMATCH for {}: local={} expected={} - the connection is no "
                        + "longer safe to use for this dimension",
                key, localId, expectedId);
        if (client.player != null) {
            client.player.sendSystemMessage(
                    Component.literal("[infinity] registry id mismatch for " + key
                                    + " (local " + localId + ", server " + expectedId + ")")
                            .withStyle(ChatFormatting.RED));
        }
    }

    private static RegistryAccess registryAccess(Minecraft client) {
        ClientLevel level = client.level;
        if (level != null) {
            return level.registryAccess();
        }
        if (client.getConnection() != null) {
            return client.getConnection().registryAccess();
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------
    // Evidence logging: which DimensionType did the client actually resolve?
    // ---------------------------------------------------------------------------------------

    private static void onClientTick(Minecraft client) {
        BiomeAttributeProbe.tick(client);
        ClientLevel level = client.level;
        if (level == null) {
            return;
        }
        ResourceKey<Level> dimension = level.dimension();
        if (dimension.equals(lastDimension)) {
            return;
        }
        lastDimension = dimension;
        try {
            DimensionType type = level.dimensionType();
            InfinityMod.LOGGER.info(
                    "[client] LEVEL -> {} | type(minY={}, height={}, logicalHeight={}, "
                            + "ambientLight={}, skybox={}, skyLight={}, ceiling={})",
                    dimension.identifier(), type.minY(), type.height(), type.logicalHeight(),
                    type.ambientLight(), type.skybox(), type.hasSkyLight(), type.hasCeiling());
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[client] level introspection failed: {}", t.toString());
        }
    }
}
