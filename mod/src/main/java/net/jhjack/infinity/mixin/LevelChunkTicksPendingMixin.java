package net.jhjack.infinity.mixin;

import java.util.List;
import net.jhjack.infinity.server.GravityTickContainer;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.SavedTick;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** The container already has a position index by the time pendingTicks can be read. */
@Mixin(LevelChunkTicks.class)
abstract class LevelChunkTicksPendingMixin implements GravityTickContainer {
    @Shadow @Nullable private List<SavedTick<?>> pendingTicks;

    @Override
    public @Nullable List<SavedTick<?>> infinity$pendingTicks() {
        return pendingTicks;
    }
}
