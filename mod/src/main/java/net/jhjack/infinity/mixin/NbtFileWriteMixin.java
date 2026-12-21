package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import net.jhjack.infinity.server.CompressedSaveBuffer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(NbtIo.class)
abstract class NbtFileWriteMixin {
    // Only the inner call of 26.3's SYNC path overload. Its TWR, open options, codec,
    // failure path and caller's atomic replacement remain under vanilla ownership.
    @WrapOperation(method = "writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/NbtIo;writeCompressed("
                    + "Lnet/minecraft/nbt/CompoundTag;Ljava/io/OutputStream;)V"), require = 0)
    private static void infinity$coalesceFileWrites(CompoundTag tag, OutputStream owner,
                                                    Operation<Void> write) throws IOException {
        if (owner.getClass() != BufferedOutputStream.class) {
            write.call(tag, owner);
            return;
        }
        CompressedSaveBuffer batch = new CompressedSaveBuffer(owner);
        write.call(tag, batch);
        batch.finish();
    }
}
