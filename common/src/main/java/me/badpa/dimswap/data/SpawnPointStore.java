package me.badpa.dimswap.data;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Per-group personal spawn points, stored in persistent player NBT under
 * {@code DimSwap/SpawnPoints/<group>}. A player can hold an independent spawn for
 * each DimSwap group (e.g. a Survival bed AND a separate Creative spawn) without
 * one overwriting the other.
 *
 * This is distinct from {@link PlayerState}'s saved position: that is where a
 * player's group snapshot last left them; this is where they respawn after death
 * in that group.
 */
public final class SpawnPointStore {
    private static final String ROOT_KEY = "DimSwap";
    private static final String SP_KEY = "SpawnPoints";

    private SpawnPointStore() {}

    public record Spawn(ResourceKey<Level> dimension, double x, double y, double z, float yaw, float pitch) {}

    public static void set(ServerPlayer player, String group, Spawn s) {
        CompoundTag t = new CompoundTag();
        t.putString("Dimension", s.dimension().identifier().toString());
        t.putDouble("X", s.x());
        t.putDouble("Y", s.y());
        t.putDouble("Z", s.z());
        t.putFloat("Yaw", s.yaw());
        t.putFloat("Pitch", s.pitch());
        spawnRoot(player).put(group, t);
    }

    @Nullable
    public static Spawn get(ServerPlayer player, String group) {
        CompoundTag sp = spawnRoot(player);
        if (!(sp.get(group) instanceof CompoundTag)) return null;
        CompoundTag t = sp.getCompoundOrEmpty(group);
        Identifier rl = Identifier.tryParse(t.getStringOr("Dimension", ""));
        if (rl == null) return null;
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, rl);
        return new Spawn(dim,
                t.getDoubleOr("X", 0d), t.getDoubleOr("Y", 0d), t.getDoubleOr("Z", 0d),
                t.getFloatOr("Yaw", 0f), t.getFloatOr("Pitch", 0f));
    }

    public static void clear(ServerPlayer player, String group) {
        spawnRoot(player).remove(group);
    }

    private static CompoundTag spawnRoot(ServerPlayer player) {
        CompoundTag root = root(player);
        if (!(root.get(SP_KEY) instanceof CompoundTag)) {
            CompoundTag fresh = new CompoundTag();
            root.put(SP_KEY, fresh);
            return fresh;
        }
        return root.getCompoundOrEmpty(SP_KEY);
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
