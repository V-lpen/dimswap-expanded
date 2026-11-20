package me.badpa.dimswap.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/** 26.x replacement for the removed ItemStack#save / ItemStack#parse NBT helpers. */
public final class ItemNbt {
    private ItemNbt() {}

    /** Encode {@code stack} into {@code into} (keeps keys already in it, e.g. Slot). */
    public static CompoundTag save(HolderLookup.Provider regs, ItemStack stack, CompoundTag into) {
        Tag enc = ItemStack.CODEC.encodeStart(regs.createSerializationContext(NbtOps.INSTANCE), stack)
                .getOrThrow();
        if (enc instanceof CompoundTag c) into.merge(c);
        return into;
    }

    public static Optional<ItemStack> parse(HolderLookup.Provider regs, CompoundTag tag) {
        return ItemStack.CODEC.parse(regs.createSerializationContext(NbtOps.INSTANCE), tag).result();
    }

    public static ListTag writeContainer(Container c, HolderLookup.Provider regs) {
        ListTag list = new ListTag();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack stack = c.getItem(i);
            if (stack.isEmpty()) continue;
            CompoundTag slot = new CompoundTag();
            slot.putByte("Slot", (byte) i);
            list.add(save(regs, stack, slot));
        }
        return list;
    }

    public static void readContainer(Container c, ListTag list, HolderLookup.Provider regs) {
        c.clearContent();
        for (int n = 0; n < list.size(); n++) {
            CompoundTag slot = list.getCompoundOrEmpty(n);
            int i = slot.getByteOr("Slot", (byte) 0) & 255;
            if (i >= c.getContainerSize()) continue;
            parse(regs, slot).ifPresent(stack -> c.setItem(i, stack));
        }
    }
}
