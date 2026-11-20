package me.badpa.dimswap.fabric.compat;

import me.badpa.dimswap.compat.SlotNbt;

import dev.emi.trinkets.api.TrinketInventory;
import dev.emi.trinkets.api.TrinketsApi;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Optional Trinkets support. Only touched when Trinkets is loaded (and Accessories
 * is not, since Accessories' compat layer serves the Trinkets API itself), so this
 * class never loads without it. Stored as {@code {"group/slot": [items]}}.
 */
public final class TrinketsCompat {
    private TrinketsCompat() {}

    @Nullable
    public static Tag save(ServerPlayer player) {
        var comp = TrinketsApi.getTrinketComponent(player).orElse(null);
        if (comp == null) return null;
        CompoundTag out = new CompoundTag();
        for (var group : comp.getInventory().entrySet()) {
            for (Map.Entry<String, TrinketInventory> slot : group.getValue().entrySet()) {
                out.put(group.getKey() + "/" + slot.getKey(), SlotNbt.write(slot.getValue(), player.registryAccess()));
            }
        }
        return out;
    }

    public static void load(ServerPlayer player, Tag tag) {
        if (!(tag instanceof CompoundTag saved)) return;
        TrinketsApi.getTrinketComponent(player).ifPresent(comp -> {
            for (var group : comp.getInventory().entrySet()) {
                for (Map.Entry<String, TrinketInventory> slot : group.getValue().entrySet()) {
                    String key = group.getKey() + "/" + slot.getKey();
                    TrinketInventory inv = slot.getValue();
                    if (saved.contains(key, Tag.TAG_LIST)) {
                        SlotNbt.read(inv, saved.getList(key, Tag.TAG_COMPOUND), player.registryAccess());
                    } else {
                        inv.clearContent();
                    }
                    inv.markUpdate();
                }
            }
        });
    }

    public static void clear(ServerPlayer player) {
        TrinketsApi.getTrinketComponent(player).ifPresent(comp ->
                comp.getInventory().values().forEach(g -> g.values().forEach(inv -> {
                    inv.clearContent();
                    inv.markUpdate();
                })));
    }
}
