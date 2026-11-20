package me.badpa.dimswap.fabric;

import net.minecraft.nbt.CompoundTag;

/** Implemented on ServerPlayer by {@link ServerPlayerDataMixin}. */
public interface PlayerDataHolder {
    CompoundTag dimswap$getPersistentData();
}
