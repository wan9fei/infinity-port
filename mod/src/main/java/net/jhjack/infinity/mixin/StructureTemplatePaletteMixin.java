package net.jhjack.infinity.mixin;

import java.util.Map;
import java.util.function.Function;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Makes {@code StructureTemplate$Palette}'s lazy block cache thread-safe (M38).
 *
 * <h2>The crash this fixes</h2>
 * Reported by the gameplay session on 2026-11-23 (handover {@code 26-structure-template-cme.md}), two
 * consecutive server crashes with an identical stack:
 *
 * <pre>
 * java.util.ConcurrentModificationException
 *   at java.util.HashMap.computeIfAbsent
 *   at StructureTemplate$Palette.blocks(StructureTemplate.java:849)
 *   at StructureTemplate$Palette.jigsaws(StructureTemplate.java:837)
 *   at StructureTemplate.getJigsaws(StructureTemplate.java:201)
 *   at SinglePoolElement.getShuffledJigsawBlocks
 *   at JigsawPlacement$Placer.tryPlacingChildren
 *   ...
 *   at RandomNoiseChunkGenerator.createStructures
 *   at ForkJoinPool.runWorker
 * </pre>
 *
 * <h2>Why it happens here and not in vanilla</h2>
 * {@code Palette} keeps two lazy caches: a plain {@link java.util.HashMap} {@code cache} filled by
 * {@code blocks(Block)} via {@code computeIfAbsent}, and a plain (non-volatile) {@code cachedJigsaws}
 * field filled by {@code jigsaws()}. Both are filled on first use and never invalidated, which is fine
 * for vanilla's access pattern (few jigsaw structures at a time, and the first {@code getJigsaws} of a
 * template is effectively serialised behind chunk generation).
 *
 * <p>{@code StructureTemplateManager} caches one {@code StructureTemplate} per resource location, so
 * <b>every</b> dimension and every chunk that places the same village/bastion/trial-chamber piece
 * shares one {@code Palette} instance. This port runs {@code structurePool=all} (each generated biome
 * draws 0-6 structures out of 53 keys) and the relay builds several dimensions at once, so two
 * {@code ForkJoinPool} workers can reach the same palette's first {@code getJigsaws} simultaneously -
 * and JDK's {@code HashMap.computeIfAbsent} is explicitly not safe under concurrent structural
 * modification.
 *
 * <h2>Why a {@code @Redirect} and not an {@code @Overwrite}</h2>
 * The whole hazard is one call: {@code cache.computeIfAbsent(block, lambda)}. Redirecting that single
 * call to a helper that holds the map's monitor fixes it without re-implementing
 * {@code blocks(Block)} (an {@code @Overwrite} would have to reproduce the filter lambda exactly, and
 * would silently diverge if a future 26.x changes it).
 *
 * <p>The remaining race - two threads both computing {@code cachedJigsaws} - is benign: the
 * computation is a pure function of the immutable {@code blocks} list, so both threads build an equal
 * list and the last assignment wins. Only the map mutation could corrupt state, and that is what is
 * serialised here.
 *
 * <p>The lock is the palette's own private map instance, so two different templates never contend, and
 * after the first fill every call is a plain {@code get} that does not even enter the helper's critical
 * section contentiously.
 */
@Mixin(StructureTemplate.Palette.class)
public abstract class StructureTemplatePaletteMixin {

    /**
     * Replaces {@code Map#computeIfAbsent} inside {@code blocks(Block)} with a synchronised version.
     *
     * <p>{@code method = "blocks"} would be ambiguous with the no-argument {@code blocks()}, so the
     * descriptor is spelled out. {@code require = 1} makes a silent mismatch fail loudly at load time
     * instead of leaving the crash unfixed.
     *
     * @param cache  the palette's private cache map (the lock object)
     * @param key    the block being looked up
     * @param mapper the original {@code computeIfAbsent} function (the filter lambda)
     * @return the cached or freshly computed list
     */
    @Redirect(
            method = "blocks(Lnet/minecraft/world/level/block/Block;)Ljava/util/List;",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"),
            require = 1)
    private Object infinity$synchronizedComputeIfAbsent(Map<Object, Object> cache, Object key,
                                                        Function<Object, Object> mapper) {
        synchronized (cache) {
            return cache.computeIfAbsent(key, mapper);
        }
    }
}
