package net.jhjack.infinity.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * {@code infinity:zone} 鈥?20w14infinity's "Leftover" (in-game name: Zone / 缁撶晫).
 *
 * <p>Verbatim port of {@code net.minecraft.world.level.block.ZoneBlock}:
 *
 * <ul>
 *   <li><b>invisible</b>: {@code RenderShape.INVISIBLE}, empty collision shape, but a full visual
 *       shape and {@code getShadeBrightness = 1.0} so the light engine treats it as air-like;</li>
 *   <li><b>no ambient light</b>: {@code propagatesSkylightDown = true};</li>
 *   <li>{@link #animateTick}: up to three {@code COMPOSTER} (happy-villager) particles per tick;</li>
 *   <li>{@link #entityInside}: living entities get Poison IV (60 ticks, amplifier 3) and Blindness II
 *       (60 ticks, amplifier 1), both ambient and visible; item entities have their vertical velocity
 *       doubled ({@code deltaMovement * (0, 2, 0)}) 鈥?the wiki's "gravity changes" behaviour.</li>
 * </ul>
 *
 * <p>The 20w14 block also cannot be replaced by placing a block into it, and pistons cannot push or
 * break it: those come from {@code Material.BARRIER} + {@code strength(-1, 3600000.8)} +
 * {@code noDrops()} in the registration, which {@link ModBlocks} reproduces.
 */
public class ZoneBlock extends Block {

    public ZoneBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                  CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return Shapes.block();
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state) {
        return true;
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        double x = pos.getX() + 0.5;
        double y = pos.getY();
        double z = pos.getZ() + 0.5;
        for (int i = 0; i < 3; i++) {
            if (random.nextBoolean()) {
                level.addParticle(ParticleTypes.COMPOSTER,
                        x + random.nextFloat() / 5.0F,
                        y + (0.5 - random.nextFloat()),
                        z + random.nextFloat() / 5.0F,
                        0.0, 0.0, 0.0);
            }
        }
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity,
                                InsideBlockEffectApplier effectApplier, boolean isPrecise) {
        if (entity instanceof LivingEntity living) {
            living.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 3, true, true));
            living.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 60, 1, true, true));
        }
        if (entity instanceof ItemEntity item) {
            item.setDeltaMovement(item.getDeltaMovement().multiply(0.0, 2.0, 0.0));
        }
    }
}
