package me.badpa.dimswap.compat;

import me.badpa.dimswap.config.Config;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * One optional accessory-slot mod (Trinkets, Accessories, Curios). Implementations live in
 * the loader modules since they compile against loader-specific APIs; they are only
 * consulted when {@link #enabled} says the mod is loaded and the group saves it.
 */
public interface SlotCompat {
    /** Key the saved slots are stored under in a state snapshot. */
    String tagKey();

    /** True if the mod is loaded and this group's save flags include it. */
    boolean enabled(Config.SaveFlags flags);

    @Nullable
    Tag save(ServerPlayer player);

    void load(ServerPlayer player, Tag tag);

    void clear(ServerPlayer player);
}
