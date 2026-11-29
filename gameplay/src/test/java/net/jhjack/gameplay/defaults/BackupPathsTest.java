package net.jhjack.gameplay.defaults;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** {@link BackupPaths} 的纯逻辑测试。 */
class BackupPathsTest {

    @Test
    void timestampUsesExpectedFormat() {
        String timestamp = BackupPaths.timestamp(LocalDateTime.of(2026, 11, 26, 12, 34, 56));
        assertEquals("20261126-123456", timestamp);
        assertTrue(timestamp.matches("\\d{8}-\\d{6}"));
    }

    @Test
    void backupPathAppendsRequiredSuffix() {
        Path target = Path.of("C:/run", "server.properties");
        Path backup = BackupPaths.backupPath(target, "20261126-123456");
        assertEquals("server.properties.bak-gameplay-defaults-20261126-123456",
                backup.getFileName().toString());
        assertEquals(target.getParent(), backup.getParent());
    }

    @Test
    void uniqueBackupPathAppendsCounterWhenTaken() {
        Path target = Path.of("C:/run", "infinity-gameplay.json");
        Set<Path> existing = new HashSet<>();
        Path first = BackupPaths.uniqueBackupPath(target, "20261126-123456", existing::contains);
        assertEquals("infinity-gameplay.json.bak-gameplay-defaults-20261126-123456",
                first.getFileName().toString());
        existing.add(first);
        Path second = BackupPaths.uniqueBackupPath(target, "20261126-123456", existing::contains);
        assertEquals("infinity-gameplay.json.bak-gameplay-defaults-20261126-123456-2",
                second.getFileName().toString());
        assertNotEquals(first, second);
        existing.add(second);
        Path third = BackupPaths.uniqueBackupPath(target, "20261126-123456", existing::contains);
        assertTrue(third.getFileName().toString().endsWith("-3"));
    }

    @Test
    void uniqueBackupPathRefusesToOverwrite1000Backups() {
        Path target = Path.of("C:/run", "x.properties");
        assertThrows(IllegalStateException.class, () -> BackupPaths.uniqueBackupPath(
                target, "ts", path -> true));
    }

    @Test
    void suffixPrefixIsStableForE2eScripts() {
        assertEquals(".bak-gameplay-defaults-", BackupPaths.SUFFIX_PREFIX);
        assertFalse(BackupPaths.SUFFIX_PREFIX.isBlank());
    }
}
