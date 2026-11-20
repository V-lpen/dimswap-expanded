package me.badpa.dimswap.data;

import me.badpa.dimswap.platform.Platform;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * DimSwap's persistent per-player compound. NeoForge already has one on every entity
 * ({@code getPersistentData}, saved under {@code NeoForgeData}); on Fabric a mixin adds
 * one saved under {@code dimswap:data}. The loader module decides via {@link Platform}.
 */
public final class PData {
    private PData() {}

    /** Top-level key of the compound in the saved player .dat. */
    public static String key() {
        return Platform.get().persistentDataKey();
    }

    public static CompoundTag get(ServerPlayer player) {
        return Platform.get().persistentData(player);
    }
}
