package me.badpa.dimswap.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * Fabric stand-in for NeoForge's {@code Entity#getPersistentData()}. The compound
 * lives on every ServerPlayer (added by {@code ServerPlayerMixin}) and is saved
 * under the top-level {@link #KEY} tag of the player .dat.
 */
public final class PData {
    public static final String KEY = "dimswap:data";

    private PData() {}

    public interface Holder {
        CompoundTag dimswap$getPersistentData();
        void dimswap$setPersistentData(CompoundTag tag);
    }

    public static CompoundTag get(ServerPlayer player) {
        return ((Holder) player).dimswap$getPersistentData();
    }

    public static void set(ServerPlayer player, CompoundTag tag) {
        ((Holder) player).dimswap$setPersistentData(tag);
    }
}
