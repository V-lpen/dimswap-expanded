package me.badpa.dimswap.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Persists per-group player snapshots inside the player's persistent NBT.
 * Each player carries a "DimSwap" compound, keyed by group name → snapshot.
 */
public final class StateStore {
    private static final String ROOT_KEY = "DimSwap";
    private static final String ACTIVE_KEY = "ActiveGroup";

    private StateStore() {}

    public static void save(ServerPlayer player, String group, PlayerState state) {
        CompoundTag root = root(player);
        root.put(group, state.toNbt());
    }

    @Nullable
    public static PlayerState load(ServerPlayer player, String group) {
        CompoundTag root = root(player);
        if (!(root.get(group) instanceof CompoundTag)) return null;
        return PlayerState.fromNbt(root.getCompoundOrEmpty(group));
    }

    public static void clear(ServerPlayer player, String group) {
        CompoundTag root = root(player);
        root.remove(group);
    }

    /** The group whose state the player's LIVE inventory/xp/etc currently belongs to, or null if unknown. */
    @Nullable
    public static String getActive(ServerPlayer player) {
        CompoundTag root = root(player);
        return root.contains(ACTIVE_KEY) ? root.getStringOr(ACTIVE_KEY, null) : null;
    }

    public static void setActive(ServerPlayer player, String group) {
        root(player).putString(ACTIVE_KEY, group);
    }

    public static boolean has(ServerPlayer player, String group) {
        return (root(player).get(group) instanceof CompoundTag);
    }

    private static CompoundTag root(ServerPlayer player) {
        CompoundTag data = PData.get(player);
        if (!(data.get(ROOT_KEY) instanceof CompoundTag)) {
            CompoundTag fresh = new CompoundTag();
            data.put(ROOT_KEY, fresh);
            return fresh;
        }
        return data.getCompoundOrEmpty(ROOT_KEY);
    }
}
