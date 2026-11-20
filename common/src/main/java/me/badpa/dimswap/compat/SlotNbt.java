package me.badpa.dimswap.compat;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Container &lt;-&gt; NBT list helper shared by the accessory-slot compat classes. */
public final class SlotNbt {
    private SlotNbt() {}

    public static ListTag write(Container c, HolderLookup.Provider regs) {
        ListTag list = new ListTag();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack stack = c.getItem(i);
            if (stack.isEmpty()) continue;
            CompoundTag slot = new CompoundTag();
            slot.putInt("Slot", i);
            list.add(stack.save(regs, slot));
        }
        return list;
    }

    /** Clears {@code c} then fills it from {@code list}. Items for slots that no longer exist are dropped. */
    public static void read(Container c, ListTag list, HolderLookup.Provider regs) {
        c.clearContent();
        for (Tag t : list) {
            if (!(t instanceof CompoundTag slot)) continue;
            int i = slot.getInt("Slot");
            if (i < 0 || i >= c.getContainerSize()) continue;
            ItemStack.parse(regs, slot).ifPresent(stack -> c.setItem(i, stack));
        }
    }
}
