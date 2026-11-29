package net.jhjack.gameplay;

import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 纯工具方法（不持有状态）：落点兜底、维度人话名字、坐标格式化。 */
public final class GameplaySupport {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    private GameplaySupport() {}

    /**
     * 保证落点可站立：<b>先信主模组契约，只有真的不可站时才动方块</b>。
     *
     * <p>P0 修复：旧实现用 {@code isAir()} 判定 feet/head，把「非空气但可穿过」的方块
     * （矮草/蕨/绯红菌索/藤/雪层等）误判成「不安全」，于是脚下明明是真实地面也照铺 3×3 石头台，
     * 把草方块/菌岩替换成石头。现在改用主模组 {@code SpawnFinder} 的同款判定：
     * feet/head 只需 {@code isPassable}（空气或非 solid 非流体），below 只需 {@code isStandable}
     * （非空气、非流体、有碰撞形状的 solid 方块）。
     *
     * <p>处理顺序：
     *
     * <ol>
     *   <li>{@link SpawnFinder#isSafeStand} 成立 → <b>直接返回，绝不动方块</b>；</li>
     *   <li>清 feet/head 的「非空气且非流体」方块（植物/雪层/意外 solid），流体不清（避免挖空水/岩浆柱）；</li>
     *   <li>只有 below 确实不可站立（空气/流体/可穿过）才补一块 STONE，<b>不替换已有真实地面</b>；</li>
     *   <li>再判一次；仍不可站（典型：落点在水/岩浆列）→ {@link SpawnFinder#findGroundBelow}
     *       找同一列下方真实地面，清掉其 feet/head 后返回该点；</li>
     *   <li>最后兜底（确实找不到任何可站面）才铺 3×3 石头台并 WARN，日志写明原因。</li>
     * </ol>
     *
     * @return 最终落点（可能是原 {@code spawn}，也可能是下方找到的真实地面）
     */
    public static BlockPos ensureFooting(ServerLevel level, BlockPos spawn) {
        if (level == null || spawn == null) {
            return spawn;
        }
        // 1) 主模组契约成立时绝不动方块（这是 P0 的唯一正确分支）。
        if (SpawnFinder.isSafeStand(level, spawn)) {
            return spawn;
        }

        // 2) 清理 feet/head：非空气且非流体 → 空气。植物/雪层等「可穿过但不空气」在这里清掉；
        //    意外 solid 也清（保命优先）。流体保持，交给第 4 步找真实地面。
        int cleared = clearFeetAndHead(level, spawn);
        // 3) 只有 below 真的不能站（空气/流体/可穿过）才补地板，避免替换真实地面。
        boolean floorAdded = false;
        if (!isStandable(level.getBlockState(spawn.below()))) {
            level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
            floorAdded = true;
        }
        if (cleared > 0 || floorAdded) {
            LOG.info("[gameplay] 落点 {} 原本不可直接站立：清理 {} 格 feet/head 遮挡方块{}",
                    format(spawn), cleared, floorAdded ? "，并在 below 补一块石头" : "");
        }
        if (SpawnFinder.isSafeStand(level, spawn)) {
            return spawn;
        }

        // 4) 本列仍不可站（例如落点在水/岩浆柱）：向主模组求同列下方真实地面。
        BlockPos ground = SpawnFinder.findGroundBelow(level, spawn.getX(), spawn.getZ(), spawn.getY());
        if (ground != null) {
            int clearedBelow = clearFeetAndHead(level, ground);
            if (SpawnFinder.isSafeStand(level, ground)) {
                LOG.info("[gameplay] 落点 {} 不可站，改用同列下方真实地面 {}{}",
                        format(spawn), format(ground),
                        clearedBelow > 0 ? "（清理 " + clearedBelow + " 格植物/遮挡方块）" : "");
                return ground;
            }
        }

        // 5) 兜底：整列确实找不到任何可站面时才铺平台，并 WARN 写明原因。
        LOG.warn("[gameplay] 落点 {} 整列都找不到可站立面（两格可通过 + 下方可站立），"
                + "铺设 3x3 石头台兜底；若频繁出现请检查主模组 SpawnFinder", format(spawn));
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(spawn.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(spawn.offset(dx, 0, dz), air);
                level.setBlockAndUpdate(spawn.offset(dx, 1, dz), air);
            }
        }
        return spawn;
    }

    /**
     * 清理某点 feet/head 的遮挡方块；只处理「非空气且非流体」，返回清理格数。
     *
     * <p>流体不清：把水/岩浆清成空气会在水柱里挖出空洞，交给 {@link SpawnFinder#findGroundBelow} 处理。
     */
    private static int clearFeetAndHead(ServerLevel level, BlockPos pos) {
        int cleared = 0;
        BlockState feet = level.getBlockState(pos);
        if (!feet.isAir() && feet.getFluidState().isEmpty()) {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            cleared++;
        }
        BlockState head = level.getBlockState(pos.above());
        if (!head.isAir() && head.getFluidState().isEmpty()) {
            level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
            cleared++;
        }
        return cleared;
    }

    /** 与主模组 {@code SpawnFinder} 同款：「有碰撞形状、非空气、非流体」。 */
    private static boolean isStandable(BlockState state) {
        return !state.isAir() && state.getFluidState().isEmpty() && state.isSolid();
    }

    /** 维度的人话名字：G 维度给短名，随机维度说明是现生成的。 */
    public static String displayName(int id) {
        String special = SpecialDimensionIds.isSpecial(id) ? SpecialDimensionIds.name(id) : null;
        return special != null ? "special/" + special : "随机生成世界";
    }

    /** 维度的完整展示：{@code infinity:dim_x（随机生成世界）}。 */
    public static String dimensionLabel(int id) {
        return DimensionManager.dimensionName(id) + "（" + displayName(id) + "）";
    }

    public static String format(BlockPos pos) {
        return pos == null ? "?" : "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }
}
