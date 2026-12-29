package net.jhjack.gameplay.bingo;

import com.google.common.hash.Hashing;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Local conditions are never bundled or copied into saves. Vanilla decodes the merged map. */
public final class PrivateBingoAdvancements {
    private static final Logger LOG = LoggerFactory.getLogger("gameplay");
    // prepare_bingo_bac.py, 26.3 / YPEkY5bZ. Hash the sorted path, NUL, JSON, NUL
    // for each selected task, independent of ZIP order, timestamps and zlib version.
    private static final String CONDITIONS = "ee8207bedd46fb7fb7dba9699d8875229d937b82ee4bdf7192bf9014ddbffebd";
    private static final int MAX_ENTRY = 16 * 1024;

    private PrivateBingoAdvancements() {}

    public static Map<Identifier, Resource> merge(Map<Identifier, Resource> files, Path archive) {
        return merge(files, archive, CONDITIONS);
    }

    static Map<Identifier, Resource> merge(Map<Identifier, Resource> files, Path archive, String expected) {
        if (!Files.isRegularFile(archive)) return files;
        var ids = BingoDistribution.requiredAdvancements().stream()
                .map(id -> id.withPrefix("advancement/").withSuffix(".json")).sorted().toList();
        if (files.keySet().containsAll(ids)) return files;
        var info = new PackLocationInfo("infinity-gameplay:private_conditions",
                Component.literal("Infinity Bingo"), PackSource.WORLD, Optional.empty());
        // Read only the catalogue entries. Never activate the ZIP itself, its
        // pack metadata, functions, tags, rewards or other arbitrary resources.
        try (var source = new FilePackResources.FileResourcesSupplier(archive).openMetadata(info)) {
            if (!(source instanceof PackResources pack)) return files;
            var pending = new HashMap<Identifier, Resource>();
            var hash = Hashing.sha256().newHasher();
            for (var id : ids) {
                var resource = pack.getResource(PackType.SERVER_DATA, id);
                if (resource == null) throw new IOException("Missing " + id);
                byte[] data;
                try (var input = resource.get()) {
                    data = input.readNBytes(MAX_ENTRY + 1);
                }
                if (data.length > MAX_ENTRY) throw new IOException("Oversized " + id);
                hash.putString("data/" + id.getNamespace() + "/" + id.getPath(), StandardCharsets.UTF_8)
                        .putByte((byte) 0).putBytes(data).putByte((byte) 0);
                // Parallel registry decoding happens after the ZIP is closed.
                if (!files.containsKey(id))
                    pending.put(id, new Resource(pack, () -> new ByteArrayInputStream(data)));
            }
            if (!expected.equals(hash.hash().toString())) throw new IOException("Unexpected condition data");
            var combined = new HashMap<>(files);
            combined.putAll(pending);
            LOG.info("[gameplay] Loaded {} local Bingo advancements from {}", pending.size(), archive);
            return combined;
        } catch (IOException | RuntimeException e) {
            LOG.warn("[gameplay] Ignoring invalid local Bingo conditions {}: {}", archive, e.getMessage());
            return files;
        }
    }
}
