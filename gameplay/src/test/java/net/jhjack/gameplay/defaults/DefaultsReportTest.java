package net.jhjack.gameplay.defaults;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link DefaultsReport} 的纯逻辑测试（中文汇总格式 + 第二次执行 changed=0 的文本断言）。 */
class DefaultsReportTest {

    private static DefaultsReport.Section section(String label, int changed, int unchanged,
            int skipped, boolean restart, String... details) {
        return new DefaultsReport.Section(label, changed, unchanged, skipped, restart, List.of(details));
    }

    @Test
    void rendersPerSectionSummaryAndTotals() {
        DefaultsReport report = new DefaultsReport("gameplay 需求默认值应用完成", false)
                .section(section("gamerules（全部世界）", 56, 0, 0, false, "火势蔓延关闭"))
                .section(section("relay 配置", 1, 71, 3, false, "baseTurnSeconds=300"))
                .section(section("server.properties", 8, 30, 0, true, "需重启生效"))
                .footer("主模组 infinity.properties：不覆盖");
        String text = report.render();
        assertTrue(text.contains("changed=56"));
        assertTrue(text.contains("changed=1"));
        assertTrue(text.contains("restartRequired=true"));
        assertTrue(text.contains("汇总：changed=65，unchanged=101，skipped=3"));
        assertTrue(text.contains("主模组 infinity.properties：不覆盖"));
    }

    @Test
    void dryRunIsMarkedInTitle() {
        DefaultsReport report = new DefaultsReport("预设预览", true)
                .section(section("gamerules", 56, 0, 0, false));
        String text = report.render();
        assertTrue(text.contains("dry-run"));
        assertTrue(text.contains("changed=56"));
    }

    @Test
    void secondRunReportsChangedZeroEverywhere() {
        DefaultsReport report = new DefaultsReport("gameplay 需求默认值应用完成", false)
                .section(section("gamerules（全部世界）", 0, 336, 0, false))
                .section(section("relay 配置", 0, 72, 0, false))
                .section(section("gameplay 配置", 0, 58, 0, false))
                .section(section("Bingo game-options", 0, 30, 0, false))
                .section(section("server.properties", 0, 38, 0, false));
        String text = report.render();
        assertTrue(text.contains("汇总：changed=0"));
        assertFalse(text.contains("changed=1"));
        assertFalse(text.contains("restartRequired=true"));
    }

    @Test
    void emptyReportOnlyHasTotals() {
        DefaultsReport report = new DefaultsReport("空报告", false);
        String text = report.render();
        assertEquals("空报告\n汇总：changed=0，unchanged=0，skipped=0", text.replace("\r\n", "\n"));
    }

    @Test
    void containsUsesRenderedText() {
        DefaultsReport report = new DefaultsReport("gameplay 需求默认值应用完成", false)
                .section(section("gamerules", 0, 0, 0, false, "keep_inventory=true"));
        assertTrue(report.contains("keep_inventory=true"));
        assertFalse(report.contains("bogus"));
        assertEquals(0, report.totalChanged());
    }
}
