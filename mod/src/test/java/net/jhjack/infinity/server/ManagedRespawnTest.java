package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer.RespawnConfig;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData.RespawnData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ManagedRespawnTest {
    @BeforeAll
    static void init() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static RespawnConfig point(BlockPos pos) {
        var dim = ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("infinity", "dim_2068941931"));
        return new RespawnConfig(RespawnData.of(dim, pos, 0, 0), true);
    }

    private static ManagedRespawn reload(ManagedRespawn record) {
        var data = ManagedRespawn.CODEC.encodeStart(NbtOps.INSTANCE, record).getOrThrow();
        return ManagedRespawn.CODEC.parse(NbtOps.INSTANCE, data).getOrThrow();
    }

    @Test
    void commandAndAutomaticPointUseTheSameForcedFlagEvenWhenTheCoordinatesAreIdentical() {
        var entry = point(new BlockPos(11, 116, -1));
        var state = new ManagedRespawn(entry, Optional.empty(), false);
        var command = point(new BlockPos(11, -2, -1));
        var same = point(entry.respawnData().pos());
        assertEquals(entry, same);
        assertTrue(state.owns(entry)); // vanilla copyRespawnPosition reuses this object
        assertFalse(state.owns(command));
        assertFalse(state.owns(same)); // a fresh /spawnpoint record even at the same coordinates
        assertFalse(state.owns(new RespawnConfig(entry.respawnData(), false)));
        assertFalse(state.owns(null));
    }

    @Test
    void onlyAnExactSavedEntryCanRebindOnLogin() {
        var entry = point(new BlockPos(13, -2, 1));
        var restored = reload(new ManagedRespawn(entry, Optional.empty(), false));
        assertFalse(restored.owns(entry));
        assertTrue(restored.rebindAfterLoad(entry).owns(entry));
        assertNull(restored.rebindAfterLoad(null));
        assertNull(restored.rebindAfterLoad(point(entry.respawnData().pos().above())));
        assertNull(restored.rebindAfterLoad(new RespawnConfig(entry.respawnData(), false)));
        var elsewhere = RespawnData.of(Level.OVERWORLD, entry.respawnData().pos(), 0, 0);
        assertNull(restored.rebindAfterLoad(new RespawnConfig(elsewhere, true)));
        var rotated = RespawnData.of(entry.respawnData().dimension(), entry.respawnData().pos(), 4, 0);
        assertNull(restored.rebindAfterLoad(new RespawnConfig(rotated, true)));
    }

    @Test
    void aDeepRepairAndThePreEntryBedSurviveSavingTogether() {
        var entry = point(new BlockPos(5, -35, 3));
        var previous = new RespawnConfig(RespawnData.of(Level.OVERWORLD, BlockPos.ZERO, 31, -12), false);
        var saved = new ManagedRespawn(entry, Optional.of(previous), true);
        var loaded = reload(saved).rebindAfterLoad(entry);
        assertNotNull(loaded);
        assertEquals(previous, loaded.previous().orElseThrow());
        assertTrue(loaded.owns(entry));
        assertFalse(RespawnPolicy.matchesArrival(entry.respawnData().pos(), new BlockPos(5, 66, 3), 16, 32));
        for (var trigger : new RespawnPolicy.Trigger[]{RespawnPolicy.Trigger.TICK, RespawnPolicy.Trigger.RESPAWN}) {
            for (boolean safe : new boolean[]{true, false}) {
                var v = new RespawnPolicy.View(true, trigger, 7, 7, loaded.owns(entry), safe,
                        loaded.repaired(), true, false, true);
                assertEquals(safe ? RespawnPolicy.Action.KEEP : RespawnPolicy.Action.REPAIR,
                        RespawnPolicy.decide(v).action());
            }
        }
    }
}
