package net.jhjack.gameplay.defaults;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /gameplay defaults} 的中文汇总报告（纯逻辑，命令层只负责发送文本）。
 *
 * <p>每类配置一行：{@code changed=...，unchanged=...，skipped=...}，需要重启的类别标记
 * {@code restartRequired=true}。所有行都不含 Minecraft 类型，便于单测断言输出格式
 * 与「第二次执行 changed=0」。
 */
public final class DefaultsReport {

    /** 单类配置的应用结果。 */
    public record Section(String label, int changed, int unchanged, int skipped,
            boolean restartRequired, List<String> details) {
        public Section {
            details = details == null ? List.of() : List.copyOf(details);
        }

        public String summaryLine() {
            return label + "：changed=" + changed + "，unchanged=" + unchanged + "，skipped=" + skipped
                    + (restartRequired ? "，restartRequired=true" : "，restartRequired=false");
        }
    }

    private final String title;
    private final boolean dryRun;
    private final List<Section> sections = new ArrayList<>();
    private final List<String> footers = new ArrayList<>();

    public DefaultsReport(String title, boolean dryRun) {
        this.title = title;
        this.dryRun = dryRun;
    }

    public DefaultsReport section(Section section) {
        sections.add(section);
        return this;
    }

    public DefaultsReport footer(String line) {
        footers.add(line);
        return this;
    }

    public boolean dryRun() {
        return dryRun;
    }

    public List<Section> sections() {
        return List.copyOf(sections);
    }

    /** 汇总：所有类别的 changed/unchanged/skipped 之和。 */
    public int totalChanged() {
        return sections.stream().mapToInt(Section::changed).sum();
    }

    public int totalUnchanged() {
        return sections.stream().mapToInt(Section::unchanged).sum();
    }

    public int totalSkipped() {
        return sections.stream().mapToInt(Section::skipped).sum();
    }

    public boolean anyRestartRequired() {
        return sections.stream().anyMatch(Section::restartRequired);
    }

    /** 渲染为多行中文文本（命令层按行拆成 [玩法] 消息，日志用同文本 INFO）。 */
    public String render() {
        StringBuilder sb = new StringBuilder();
        sb.append(title);
        if (dryRun) {
            sb.append("（dry-run：只计算差异，不写文件/不改 gamerule/不 reload）");
        }
        for (Section section : sections) {
            sb.append('\n').append(section.summaryLine());
            for (String detail : section.details()) {
                if (detail != null && !detail.isBlank()) {
                    sb.append('\n').append("  · ").append(detail);
                }
            }
        }
        sb.append('\n').append("汇总：changed=").append(totalChanged())
                .append("，unchanged=").append(totalUnchanged())
                .append("，skipped=").append(totalSkipped());
        if (anyRestartRequired()) {
            sb.append("；有类别需重启生效（见 restartRequired=true 行）");
        }
        for (String footer : footers) {
            sb.append('\n').append(footer);
        }
        return sb.toString();
    }

    /** 报告里是否包含某段文本（e2e/单测断言用）。 */
    public boolean contains(String text) {
        return render().contains(text);
    }
}
