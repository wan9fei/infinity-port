package net.jhjack.gameplay;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

/**
 * {@link MainModPerfProbe} 的降级测试（0.9.19）。
 *
 * <p>单测环境没有主模组 {@code PerformanceGuard}（compileOnly 不进测试运行时），所以这里验证的是
 * “主模组没有 M37 API 时 gameplay 必须安静降级”：不抛错、不返回 null、状态行返回 {@code null}
 * （调用方跳过该行），且重复调用结果稳定（反射解析只做一次）。
 *
 * <p>真实 M37 主模组下的正路径由 dev 服务器 e2e 验证（{@code /gameplay status} 出现
 * 「主模组 watchdog：实体类卡顿就地清理 … 次」）。
 */
class MainModPerfProbeTest {

    @Test
    void availableIsFalseWithoutMainModOnTestClasspath() {
        assertFalse(MainModPerfProbe.available(),
                "单测环境没有主模组 PerformanceGuard，应报告不可用");
    }

    @Test
    void entityCleanupCountReturnsSentinelWhenUnavailable() {
        assertEquals(-1, MainModPerfProbe.entityCleanupCount(),
                "不可用时应返回 -1（而不是 0，避免误显示「清理 0 次」）");
    }

    @Test
    void lastCleanupSummaryIsNeverNull() {
        String summary = MainModPerfProbe.lastCleanupSummary();
        assertNotNull(summary, "摘要永远不能是 null");
        assertEquals("", summary, "不可用时为空串");
    }

    @Test
    void statusLineIsNullWhenUnavailable() {
        assertEquals(null, MainModPerfProbe.statusLine(),
                "主模组没有 M37 API 时状态行返回 null，调用方跳过该行");
    }

    @Test
    void repeatedCallsAreStableAndNeverThrow() {
        assertDoesNotThrow(() -> {
            for (int i = 0; i < 5; i++) {
                MainModPerfProbe.available();
                MainModPerfProbe.entityCleanupCount();
                MainModPerfProbe.lastCleanupSummary();
                MainModPerfProbe.statusLine();
            }
        });
    }
}
