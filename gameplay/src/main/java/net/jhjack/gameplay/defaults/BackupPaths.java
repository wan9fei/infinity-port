package net.jhjack.gameplay.defaults;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * 备份文件命名：所有 {@code /gameplay defaults} 的写入都先备份为
 * {@code <原文件名>.bak-gameplay-defaults-<yyyymmdd-hhmmss>}。
 *
 * <p>同一秒内对同一文件多次写入（不太可能，但 dry-run/重试可能）追加 {@code -2/-3...}
 * 保证不覆盖已有备份。纯函数，便于单测。
 */
public final class BackupPaths {

    public static final String SUFFIX_PREFIX = ".bak-gameplay-defaults-";
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);

    private BackupPaths() {}

    /** 时间戳格式 {@code yyyyMMdd-HHmmss}（本地时区）。 */
    public static String timestamp(LocalDateTime time) {
        return TIMESTAMP.format(time);
    }

    /** 不检查冲突的备份路径。 */
    public static Path backupPath(Path target, String timestamp) {
        return target.resolveSibling(target.getFileName() + SUFFIX_PREFIX + timestamp);
    }

    /**
     * 唯一备份路径：若候选已存在，依次尝试 {@code ...-<ts>-2}, {@code -3}...
     *
     * @param exists 文件存在性判断（生产代码用 {@code Files::exists}，单测用内存 set）
     */
    public static Path uniqueBackupPath(Path target, String timestamp, Predicate<Path> exists) {
        Path candidate = backupPath(target, timestamp);
        if (!exists.test(candidate)) {
            return candidate;
        }
        for (int i = 2; i < 1000; i++) {
            Path retry = target.resolveSibling(target.getFileName() + SUFFIX_PREFIX + timestamp + "-" + i);
            if (!exists.test(retry)) {
                return retry;
            }
        }
        throw new IllegalStateException("备份路径冲突过多: " + candidate);
    }
}
