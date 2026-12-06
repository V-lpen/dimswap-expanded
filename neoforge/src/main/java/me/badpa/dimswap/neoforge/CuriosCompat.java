package me.badpa.dimswap.neoforge;

import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;

/**
 * Optional Curios compatibility. Only invoked once Curios is known to be loaded,
 * so this class is never classloaded when Curios is missing - no ClassNotFound.
 */
final class CuriosCompat {
    private CuriosCompat() {}

    /** Returns the serialized Curios inventory, or null if unavailable. */
    @Nullable
    public static Tag save(ServerPlayer player) {
        return CuriosApi.getCuriosInventory(player)
                .map(ICuriosItemHandler::writeTag)
                .orElse(null);
    }

    public static void load(ServerPlayer player, Tag tag) {
        if (tag == null) return;
        CuriosApi.getCuriosInventory(player).ifPresent(handler -> {
            // readTag also resets Curios' "last ticked" stacks to the new contents, so Curios would never
            // see the swap: no unequip/equip for the curios involved and no resync, leaving the client with
            // the old curios (and their effects) until the Curios screen is opened. Keep what Curios last
            // ticked, so its next tick sees every changed slot, runs the hooks and syncs the client.
            java.util.Map<String, net.minecraft.world.item.ItemStack[]> seen = new java.util.HashMap<>();
            java.util.Map<String, net.minecraft.world.item.ItemStack[]> seenCosmetic = new java.util.HashMap<>();
            handler.getCurios().forEach((id, sh) -> {
                seen.put(id, previous(sh.getStacks()));
                seenCosmetic.put(id, previous(sh.getCosmeticStacks()));
            });
            handler.readTag(tag);
            // readTag swaps in new slot handlers: look the inventory up again to reach them
            CuriosApi.getCuriosInventory(player).ifPresent(fresh -> fresh.getCurios().forEach((id, sh) -> {
                restorePrevious(sh.getStacks(), seen.get(id));
                restorePrevious(sh.getCosmeticStacks(), seenCosmetic.get(id));
            }));
        });
    }

    private static net.minecraft.world.item.ItemStack[] previous(
            top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler st) {
        var out = new net.minecraft.world.item.ItemStack[st.getSlots()];
        for (int i = 0; i < out.length; i++) out[i] = st.getPreviousStackInSlot(i).copy();
        return out;
    }

    private static void restorePrevious(top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler st,
                                        net.minecraft.world.item.ItemStack[] prev) {
        for (int i = 0; i < st.getSlots(); i++) {
            // slots that didn't exist before count as empty, so a curio in them is seen as newly equipped
            st.setPreviousStackInSlot(i, prev != null && i < prev.length ? prev[i] : net.minecraft.world.item.ItemStack.EMPTY);
        }
    }

    /** Clears every Curios slot the player currently has. */
    public static void clear(ServerPlayer player) {
        CuriosApi.getCuriosInventory(player).ifPresent(CuriosCompat::clearHandler);
    }

    /** Slots whose stack differs from the one Curios last ticked (see SlotCompat#pendingChanges). */
    public static int pendingChanges(ServerPlayer player) {
        return CuriosApi.getCuriosInventory(player).map(h -> {
            int n = 0;
            for (var sh : h.getCurios().values()) {
                var st = sh.getStacks();
                for (int i = 0; i < st.getSlots(); i++) {
                    if (!net.minecraft.world.item.ItemStack.matches(st.getStackInSlot(i), st.getPreviousStackInSlot(i))) n++;
                }
            }
            return n;
        }).orElse(-1);
    }

    /** Self-test only: previous stacks = current, as after a Curios tick. */
    public static void settle(ServerPlayer player) {
        CuriosApi.getCuriosInventory(player).ifPresent(h -> h.getCurios().values().forEach(sh -> {
            var st = sh.getStacks();
            for (int i = 0; i < st.getSlots(); i++) st.setPreviousStackInSlot(i, st.getStackInSlot(i).copy());
        }));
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
