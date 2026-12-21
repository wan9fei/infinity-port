package net.jhjack.infinity.mixin;

import java.util.function.Function;
import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.structures.OceanRuinPieces;
import net.minecraft.world.level.levelgen.structure.structures.RuinedPortalPiece;
import net.minecraft.world.level.levelgen.structure.structures.ShipwreckPieces;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skip secondary sea-floor scans and the portal's expansion of the chunk clip. The vanilla
 * template implementation retains the processors and dispatches the piece-specific markers. */
@Mixin({OceanRuinPieces.OceanRuinPiece.class, ShipwreckPieces.ShipwreckPiece.class, RuinedPortalPiece.class})
abstract class LandmarkTemplateMixin extends TemplateStructurePiece {
    private LandmarkTemplateMixin(StructurePieceType type, CompoundTag tag, StructureTemplateManager manager,
                                  Function<Identifier, StructurePlaceSettings> settings) {
        super(type, tag, manager, settings);
    }

    @Inject(method = "postProcess", at = @At("HEAD"), cancellable = true)
    private void infinity$placeTemplate(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
                                         RandomSource random, BoundingBox clip, ChunkPos chunk, BlockPos anchor,
                                         CallbackInfo ci) {
        if (!LandmarkPlacement.active()) return;
        // Each template owns one mutable StructurePlaceSettings whose bounding box is the
        // current slice. Parallel decoration must not swap it halfway through a placement.
        synchronized (this) {
            super.postProcess(level, structures, generator, random, clip, chunk, anchor);
        }
        if (this instanceof LandmarkPlacement.PortalApron portal) {
            portal.infinity$portalApron(level, random, getBoundingBox(), clip);
        }
        ci.cancel();
    }
}
