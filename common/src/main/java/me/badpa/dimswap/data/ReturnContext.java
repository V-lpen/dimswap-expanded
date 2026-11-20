package me.badpa.dimswap.data;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The player's persistent "sticky note": where they were immediately before they
 * entered a contextual group (e.g. Creative). Consumed when they leave that group
 * so they return to their real source dimension/position instead of a fixed one.
 *
 * Stored in persistent player NBT under {@code DimSwap/ReturnContext} so it survives
 * dimension changes, death, cloning, logout/login and server restart. Death must
 * NOT consume it — only an explicit cross-group exit does.
 */
public final class ReturnContext {
    private static final String ROOT_KEY = "DimSwap";
    private static final String RC_KEY = "ReturnContext";

    public final String sourceGroup;
    public final ResourceKey<Level> sourceDimension;
    public final double x, y, z;
    public final float yaw, pitch;

    public ReturnContext(String sourceGroup, ResourceKey<Level> sourceDimension,
                         double x, double y, double z, float yaw, float pitch) {
        this.sourceGroup = sourceGroup;
        this.sourceDimension = sourceDimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    /** Snapshot the player's current dimension/position as a ReturnContext. */
    public static ReturnContext fromCurrent(ServerPlayer player, String sourceGroup) {
        return new ReturnContext(
                sourceGroup,
                player.level().dimension(),
                player.getX(), player.getY(), player.getZ(),
                player.getYRot(), player.getXRot());
    }

    public static void write(ServerPlayer player, ReturnContext rc) {
        CompoundTag t = new CompoundTag();
        t.putBoolean("Active", true);
        t.putString("SourceGroup", rc.sourceGroup);
        t.putString("SourceDimension", rc.sourceDimension.location().toString());
        t.putDouble("X", rc.x);
        t.putDouble("Y", rc.y);
        t.putDouble("Z", rc.z);
        t.putFloat("Yaw", rc.yaw);
        t.putFloat("Pitch", rc.pitch);
        root(player).put(RC_KEY, t);
    }

    /** Reads the active ReturnContext, or null if none is set / it is inactive / malformed. */
    @Nullable
    public static ReturnContext read(ServerPlayer player) {
        CompoundTag root = root(player);
        if (!root.contains(RC_KEY, Tag.TAG_COMPOUND)) return null;
        CompoundTag t = root.getCompound(RC_KEY);
        if (!t.getBoolean("Active")) return null;
        ResourceLocation rl = ResourceLocation.tryParse(t.getString("SourceDimension"));
        if (rl == null) return null;
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, rl);
        return new ReturnContext(
                t.getString("SourceGroup"), dim,
                t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z"),
                t.getFloat("Yaw"), t.getFloat("Pitch"));
    }

    public static boolean isActive(ServerPlayer player) {
        return read(player) != null;
    }

    /** Clear the ReturnContext. Only call after a cross-group exit has fully succeeded. */
    public static void clear(ServerPlayer player) {
        root(player).remove(RC_KEY);
    }

    private static CompoundTag root(ServerPlayer player) {
        CompoundTag data = PData.get(player);
        if (!data.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            CompoundTag fresh = new CompoundTag();
            data.put(ROOT_KEY, fresh);
            return fresh;
        }
        return data.getCompound(ROOT_KEY);
    }
}
