package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.jhjack.gameplay.VanillaTestItems;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.server.packs.resources.Resource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PrivateBingoAdvancementsTest {
    @BeforeAll static void bootstrap() { VanillaTestItems.bootstrap(); }

    @TempDir Path dir;
    private static final String STUB = "{\"criteria\":{\"test\":{\"trigger\":\"minecraft:impossible\"}}}";

    // The real conditions archive belongs to the installation, never to the repository.
    private String sample(Path file, int count) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var out = new ZipOutputStream(Files.newOutputStream(file))) {
            for (var id : BingoDistribution.requiredAdvancements().stream().sorted().limit(count).toList()) {
                String name = "data/infinity_bingo/advancement/" + id.getPath() + ".json";
                digest.update((name + '\0' + STUB + '\0').getBytes(StandardCharsets.UTF_8));
                entry(out, name, STUB);
            }
            entry(out, "data/infinity_bingo/advancement/bac/other.json", STUB);
            entry(out, "data/infinity_bingo/function/tick.mcfunction", "# unrelated");
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void entry(ZipOutputStream out, String path, String data) throws IOException {
        out.putNextEntry(new ZipEntry(path));
        out.write(data.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    @Test void absentIncompleteAndUnrecognizedArchivesLeaveOriginalMapUntouched() throws Exception {
        var zip = dir.resolve("local.zip");
        var world = Map.<net.minecraft.resources.Identifier, Resource>of();
        assertSame(world, PrivateBingoAdvancements.merge(world, zip));
        String incomplete = sample(zip, 79);
        assertSame(world, PrivateBingoAdvancements.merge(world, zip, incomplete));
        sample(zip, 80);
        assertSame(world, PrivateBingoAdvancements.merge(world, zip));
    }

    @Test void loadOnlyCataloguedEntriesAndPreserveWorldOverrides() throws Exception {
        var zip = dir.resolve("local.zip");
        String expected = sample(zip, 80);
        var all = PrivateBingoAdvancements.merge(Map.of(), zip, expected);
        assertEquals(80, all.size());
        var converter = FileToIdConverter.json("advancement");
        for (var id : BingoDistribution.requiredAdvancements()) assertTrue(all.containsKey(converter.idToFile(id)));
        assertSame(all, PrivateBingoAdvancements.merge(all, zip, expected));
        var id = converter.idToFile(BingoDistribution.requiredAdvancements().getFirst());
        var existing = Map.of(id, all.get(id));
        var merged = PrivateBingoAdvancements.merge(existing, zip, expected);
        assertSame(existing.get(id), merged.get(id));
        assertEquals(80, merged.size());
        Files.delete(zip);
        for (var file : merged.values()) assertEquals(STUB, file.readAllAsString());
    }
}
