package me.badpa.dimswap.fabric.compat;

import me.badpa.dimswap.compat.SlotNbt;

import io.wispforest.accessories.api.AccessoriesCapability;
import io.wispforest.accessories.api.AccessoriesContainer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Optional Accessories support (wispforest). Only touched when Accessories is loaded,
 * so this class never loads without it. Stored as
 * {@code {"<slot>": {"Items": [...], "Cosmetic": [...]}}}.
 */
public final class AccessoriesCompat {
    private AccessoriesCompat() {}

    @Nullable
    public static Tag save(ServerPlayer player) {
        AccessoriesCapability cap = AccessoriesCapability.get(player);
        if (cap == null) return null;
        CompoundTag out = new CompoundTag();
        for (Map.Entry<String, AccessoriesContainer> e : cap.getContainers().entrySet()) {
            CompoundTag slot = new CompoundTag();
            slot.put("Items", SlotNbt.write(e.getValue().getAccessories(), player.registryAccess()));
            slot.put("Cosmetic", SlotNbt.write(e.getValue().getCosmeticAccessories(), player.registryAccess()));
            out.put(e.getKey(), slot);
        }
        return out;
    }

    public static void load(ServerPlayer player, Tag tag) {
        if (!(tag instanceof CompoundTag saved)) return;
        AccessoriesCapability cap = AccessoriesCapability.get(player);
        if (cap == null) return;
        for (Map.Entry<String, AccessoriesContainer> e : cap.getContainers().entrySet()) {
            AccessoriesContainer c = e.getValue();
            CompoundTag slot = saved.getCompound(e.getKey()); // empty if absent → slot is cleared
            SlotNbt.read(c.getAccessories(), slot.getList("Items", Tag.TAG_COMPOUND), player.registryAccess());
            SlotNbt.read(c.getCosmeticAccessories(), slot.getList("Cosmetic", Tag.TAG_COMPOUND), player.registryAccess());
            c.markChanged();
        }
    }

    public static void clear(ServerPlayer player) {
        AccessoriesCapability cap = AccessoriesCapability.get(player);
        if (cap == null) return;
        for (AccessoriesContainer c : cap.getContainers().values()) {
            c.getAccessories().clearContent();
            c.getCosmeticAccessories().clearContent();
            c.markChanged();
        }
    }
}
