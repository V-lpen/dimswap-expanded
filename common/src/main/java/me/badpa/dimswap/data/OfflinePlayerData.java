package me.badpa.dimswap.data;

import me.badpa.dimswap.DimSwap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Reads and rewrites the on-disk {@code .dat} files of players who are NOT currently
 * online, so bulk operations (clone-mirror, import-clear) reach everyone, not just
 * connected players. Online players are handled in-memory by the caller and skipped
 * here to avoid a write race with the server's own save.
 *
 * <p>The Fabric port stores its persistent data (see {@link PData})
 * under the top-level {@code dimswap:data} compound of the saved player NBT, so the
 * DimSwap root lives at {@code root."dimswap:data".DimSwap}.
 */
public final class OfflinePlayerData {

    public static final String NEOFORGE_DATA = PData.KEY;
    public static final String DIMSWAP_ROOT = "DimSwap";

    private OfflinePlayerData() {}

    /**
     * Apply {@code mutator} to every offline player's saved root NBT compound. The
     * mutator receives the full root tag (so it can reach both {@code dimswap:data}
     * and vanilla top-level tags) and returns {@code true} if it changed anything,
     * in which case the file is rewritten.
     *
     * @return the number of offline player files that were modified.
     */
    public static int forEachOffline(MinecraftServer server, Predicate<CompoundTag> mutator) {
        Path dir = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        if (!Files.isDirectory(dir)) return 0;

        Set<String> online = new HashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            online.add(p.getUUID().toString());
        }

        int changed = 0;
        try (var stream = Files.list(dir)) {
            for (Path file : (Iterable<Path>) stream::iterator) {
                String name = file.getFileName().toString();
                if (!name.endsWith(".dat")) continue;
                String uuid = name.substring(0, name.length() - ".dat".length());
                if (online.contains(uuid)) continue;

                try {
                    CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
                    if (root == null) continue;
                    if (mutator.test(root)) {
                        NbtIo.writeCompressed(root, file);
                        changed++;
                    }
                } catch (IOException e) {
                    DimSwap.LOGGER.warn("DimSwap: failed to process offline player file {}", name, e);
                }
            }
        } catch (IOException e) {
            DimSwap.LOGGER.error("DimSwap: could not list playerdata directory {}", dir, e);
        }
        return changed;
    }

    /** Get (creating if absent) a child compound of {@code parent}. */
    public static CompoundTag childCompound(CompoundTag parent, String key) {
        if ((parent.get(key) instanceof CompoundTag)) return parent.getCompoundOrEmpty(key);
        CompoundTag fresh = new CompoundTag();
        parent.put(key, fresh);
        return fresh;
    }

    /** The DimSwap root compound inside an offline player's root NBT (created if absent). */
    public static CompoundTag dimswapRoot(CompoundTag root) {
        return childCompound(childCompound(root, NEOFORGE_DATA), DIMSWAP_ROOT);
    }
}
