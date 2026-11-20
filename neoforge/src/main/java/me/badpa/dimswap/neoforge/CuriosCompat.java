package me.badpa.dimswap.neoforge;

import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;

/**
 * Optional Curios compatibility. Only invoked once Curios is known to be loaded,
 * so this class is never classloaded when Curios is missing — no ClassNotFound.
 */
final class CuriosCompat {
    private CuriosCompat() {}

    /** Returns the serialized Curios inventory, or null if unavailable. */
    @Nullable
    public static Tag save(ServerPlayer player) {
        return CuriosApi.getCuriosInventory(player)
                .<Tag>map(h -> h.saveInventory(false))
                .orElse(null);
    }

    public static void load(ServerPlayer player, Tag tag) {
        if (tag == null) return;
        if (!(tag instanceof net.minecraft.nbt.ListTag list)) return;
        CuriosApi.getCuriosInventory(player).ifPresent(handler -> handler.loadInventory(list));
    }

    /** Clears every Curios slot the player currently has. */
    public static void clear(ServerPlayer player) {
        CuriosApi.getCuriosInventory(player).ifPresent(CuriosCompat::clearHandler);
    }

    private static void clearHandler(ICuriosItemHandler handler) {
        handler.getCurios().values().forEach(stack -> {
            var inv = stack.getStacks();
            for (int i = 0; i < inv.getSlots(); i++) {
                inv.setStackInSlot(i, net.minecraft.world.item.ItemStack.EMPTY);
            }
            var cos = stack.getCosmeticStacks();
            for (int i = 0; i < cos.getSlots(); i++) {
                cos.setStackInSlot(i, net.minecraft.world.item.ItemStack.EMPTY);
            }
        });
    }
}
