package me.badpa.dimswap.inv;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.data.OfflinePlayerData;
import me.badpa.dimswap.data.PlayerState;
import me.badpa.dimswap.data.StateStore;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * {@code /dimswap inv <player> <group> [inventory|enderchest]}: view and edit any group's inventory
 * or ender chest of a player, online or offline, in a chest window.
 *
 * <p>The group the player's live inventory belongs to is edited live; with
 * <a href="https://github.com/RazorPlay01/InvView-Forge-NeoForge">InvView</a> installed that case is
 * handed to InvView's own {@code /view inv|echest}. Other groups are DimSwap snapshots, edited here and
 * written back when the window closes. Anyone viewing a player's inventories (here or in InvView) is
 * closed out before that player changes group, so edits never land in the wrong group.
 */
public final class InvEditor {
    private InvEditor() {}

    public static final String INVVIEW_MODID = "inv_view";
    private static final String INVVIEW_PACKAGE = "com.github.razorplay01.inv_view";

    /** Inventory: 36 main + 4 armour + offhand. */
    private static final int INV_SLOTS = 41;

    public static boolean invViewLoaded() {
        return Platform.get().isModLoaded(INVVIEW_MODID);
    }

    // ── open ─────────────────────────────────────────────────────────────────

    /** @return a message for the sender on failure, else null. */
    @Nullable
    public static String open(ServerPlayer viewer, UUID targetId, String targetName, String group, boolean ender) {
        MinecraftServer server = viewer.level().getServer();
        HolderLookup.Provider regs = server.registryAccess();
        ServerPlayer online = server.getPlayerList().getPlayer(targetId);
        String active;
        CompoundTag fileRoot = null;
        if (online != null) {
            String a = StateStore.getActive(online);
            active = a != null ? a : Config.groupForDim(online.level().dimension());
        } else {
            fileRoot = readFile(server, targetId);
            if (fileRoot == null) return "No saved data for " + targetName + ".";
            active = offlineActiveGroup(fileRoot);
        }
        boolean live = group.equals(active);

        if (live && invViewLoaded()) {
            String cmd = "view " + (ender ? "echest " : "inv ") + targetName;
            server.getCommands().performPrefixedCommand(viewer.createCommandSourceStack(), cmd);
            return null;
        }

        Component title = Component.literal(targetName + " · " + group + (ender ? " · ender chest" : "")
                + (live ? " (live)" : ""));
        int rows = ender ? 3 : 5;
        int editable = ender ? 27 : INV_SLOTS;

        if (live && online != null) {
            if (online == viewer && !ender) return "That is your own live inventory — just open it.";
            Container c = ender ? online.getEnderChestInventory() : new LiveInventory(online.getInventory());
            openMenu(viewer, title, rows, editable, c, targetId, null);
            return null;
        }

        // A snapshot (or an offline player's live inventory): copy into a box, write back on close.
        String listKey = ender ? "EnderItems" : "Inventory";
        boolean vanillaFormat = live; // offline player's own Inventory uses vanilla slot numbers
        ListTag list;
        if (online != null) {
            PlayerState snap = StateStore.load(online, group);
            list = snap == null ? new ListTag() : snap.toNbt().getListOrEmpty(listKey);
        } else if (live) {
            list = fileRoot.getListOrEmpty(listKey);
        } else {
            CompoundTag ds = OfflinePlayerData.dimswapRoot(fileRoot);
            list = ds.getCompoundOrEmpty(group).getListOrEmpty(listKey);
        }
        SimpleContainer box = new SimpleContainer(rows * 9);
        for (Tag t : list) {
            CompoundTag c = (CompoundTag) t;
            byte raw = c.getByteOr("Slot", (byte) 0);
            int slot = vanillaFormat && !ender ? fromVanillaSlot(raw) : raw & 255;
            if (slot >= 0 && slot < editable) me.badpa.dimswap.data.ItemNbt.parse(regs, c).ifPresent(st -> box.setItem(slot, st));
        }
        if (!ender) for (int i = INV_SLOTS; i < 45; i++) box.setItem(i, filler());

        UUID id = targetId;
        String name = targetName;
        Consumer<SimpleContainer> writer = b -> writeBack(server, id, name, group, ender, b);
        openMenu(viewer, title, rows, editable, box, id, writer);
        return null;
    }

    private static void openMenu(ServerPlayer viewer, Component title, int rows, int editable, Container c,
                                 UUID target, @Nullable Consumer<SimpleContainer> writer) {
        viewer.openMenu(new SimpleMenuProvider((syncId, inv, p) ->
                new EditorMenu(syncId, inv, c, rows, editable, target, writer), title));
    }

    // ── write back ───────────────────────────────────────────────────────────

    private static void writeBack(MinecraftServer server, UUID id, String name, String group, boolean ender, SimpleContainer box) {
        HolderLookup.Provider regs = server.registryAccess();
        int editable = ender ? 27 : INV_SLOTS;
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        String listKey = ender ? "EnderItems" : "Inventory";
        if (online != null) {
            String active = StateStore.getActive(online);
            if (group.equals(active)) {
                // They entered this group while the window was open (should have been closed first).
                DimSwap.LOGGER.warn("DimSwap: inventory edit of {} ({}) dropped: the group is now live", name, group);
                return;
            }
            PlayerState snap = StateStore.load(online, group);
            CompoundTag tag = snap == null ? new CompoundTag() : snap.toNbt();
            tag.put(listKey, toList(box, editable, false, regs));
            StateStore.save(online, group, PlayerState.fromNbt(tag));
            DimSwap.LOGGER.info("DimSwap: edited {}'s '{}' {}", name, group, listKey);
            return;
        }
        CompoundTag root = readFile(server, id);
        if (root == null) return;
        boolean live = group.equals(offlineActiveGroup(root));
        if (live) {
            root.put(listKey, toList(box, editable, !ender, regs));
        } else {
            CompoundTag ds = OfflinePlayerData.dimswapRoot(root);
            CompoundTag snap = ds.getCompoundOrEmpty(group);
            snap.put(listKey, toList(box, editable, false, regs));
            ds.put(group, snap);
        }
        try {
            NbtIo.writeCompressed(root, playerFile(server, id));
            DimSwap.LOGGER.info("DimSwap: edited offline {}'s '{}' {}", name, group, listKey);
        } catch (IOException e) {
            DimSwap.LOGGER.error("DimSwap: could not save {}'s player file", name, e);
        }
    }

    private static ListTag toList(SimpleContainer box, int editable, boolean vanillaSlots, HolderLookup.Provider regs) {
        ListTag out = new ListTag();
        for (int i = 0; i < editable; i++) {
            ItemStack st = box.getItem(i);
            if (st.isEmpty()) continue;
            CompoundTag slot = new CompoundTag();
            slot.putByte("Slot", (byte) (vanillaSlots ? toVanillaSlot(i) : i));
            out.add(me.badpa.dimswap.data.ItemNbt.save(regs, st, slot));
        }
        return out;
    }

    /** Vanilla player-file slot numbers: 0-35 main, 100-103 armour, -106 offhand. */
    private static int fromVanillaSlot(byte b) {
        int s = b;
        if (s >= 0 && s < 36) return s;
        if (s >= 100 && s <= 103) return 36 + (s - 100);
        if (s == -106) return 40;
        return -1;
    }

    private static int toVanillaSlot(int i) {
        if (i < 36) return i;
        if (i < 40) return 100 + (i - 36);
        return -106;
    }

    // ── player files ─────────────────────────────────────────────────────────

    private static Path playerFile(MinecraftServer server, UUID id) {
        return server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat");
    }

    @Nullable
    private static CompoundTag readFile(MinecraftServer server, UUID id) {
        Path f = playerFile(server, id);
        if (!Files.isRegularFile(f)) return null;
        try {
            return NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
        } catch (IOException e) {
            DimSwap.LOGGER.warn("DimSwap: could not read {}", f, e);
            return null;
        }
    }

    private static String offlineActiveGroup(CompoundTag root) {
        CompoundTag ds = OfflinePlayerData.dimswapRoot(root);
        if (ds.getString("ActiveGroup").isPresent()) return ds.getString("ActiveGroup").get();
        Identifier rl = Identifier.tryParse(root.getStringOr("Dimension", ""));
        return rl == null ? "default" : Config.groupForDim(ResourceKey.create(Registries.DIMENSION, rl));
    }

    // ── closing viewers ──────────────────────────────────────────────────────

    /** Close every DimSwap or InvView window open on {@code target}'s inventories (edits are saved). */
    public static void closeViewersOf(ServerPlayer target) {
        for (ServerPlayer v : target.level().getServer().getPlayerList().getPlayers()) {
            if (v == target) continue;
            var menu = v.containerMenu;
            if (menu instanceof EditorMenu em) {
                if (em.target.equals(target.getUUID())) v.closeContainer();
            } else if (menu != null && menu.getClass().getName().startsWith(INVVIEW_PACKAGE)) {
                Player t = invViewTarget(menu);
                if (t == null || t.getUUID().equals(target.getUUID())) v.closeContainer();
            }
        }
    }

    /** An offline player is logging in: windows on their file are closed without saving. */
    public static void onLogin(ServerPlayer target) {
        for (ServerPlayer v : target.level().getServer().getPlayerList().getPlayers()) {
            if (v != target && v.containerMenu instanceof EditorMenu em && em.target.equals(target.getUUID())
                    && em.writer != null) {
                em.discard = true;
                v.closeContainer();
                v.sendSystemMessage(Component.literal(target.getGameProfile().name()
                        + " logged in — the editor was closed without saving. Open it again.").withStyle(ChatFormatting.YELLOW));
            }
        }
    }

    /** InvView menus keep the viewed player in a field; find it without depending on InvView. */
    @Nullable
    private static Player invViewTarget(Object menu) {
        try {
            for (Class<?> c = menu.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getParameterCount() == 0 && Player.class.isAssignableFrom(m.getReturnType())) {
                        m.setAccessible(true);
                        Object r = m.invoke(menu);
                        if (r instanceof Player p) return p;
                    }
                }
                for (Field f : c.getDeclaredFields()) {
                    if (Player.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Object r = f.get(menu);
                        if (r instanceof Player p && !(p == null)) return p;
                    }
                }
            }
        } catch (Throwable ignored) {
            // unknown layout: the caller closes the window to be safe
        }
        return null;
    }

    private static ItemStack filler() {
        ItemStack s = new ItemStack(Items.STAINED_GLASS_PANE.pick(net.minecraft.world.item.DyeColor.GRAY));
        s.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal(" "));
        return s;
    }

    // ── menu & containers ────────────────────────────────────────────────────

    /** A chest window with some slots locked, that writes its contents back when closed. */
    static final class EditorMenu extends ChestMenu {
        final UUID target;
        @Nullable final Consumer<SimpleContainer> writer;
        final int editable;
        final int boxSlots;
        final Container box;
        boolean discard;

        EditorMenu(int syncId, Inventory viewerInv, Container box, int rows, int editable, UUID target,
                   @Nullable Consumer<SimpleContainer> writer) {
            super(rows == 3 ? MenuType.GENERIC_9x3 : MenuType.GENERIC_9x5, syncId, viewerInv, box, rows);
            this.target = target;
            this.writer = writer;
            this.editable = editable;
            this.boxSlots = rows * 9;
            this.box = box;
        }

        @Override
        public void clicked(int slotId, int button, ContainerInput type, Player player) {
            if (slotId >= editable && slotId < boxSlots) return; // filler
            if (type == ContainerInput.PICKUP_ALL) {
                // collecting could pull filler panes: not allowed
                return;
            }
            super.clicked(slotId, button, type, player);
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            Slot slot = this.slots.get(index);
            if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
            if (index >= editable && index < boxSlots) return ItemStack.EMPTY;
            ItemStack st = slot.getItem();
            ItemStack copy = st.copy();
            if (index < boxSlots) {
                if (!this.moveItemStackTo(st, boxSlots, this.slots.size(), true)) return ItemStack.EMPTY;
            } else if (!this.moveItemStackTo(st, 0, editable, false)) {
                return ItemStack.EMPTY;
            }
            if (st.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
            else slot.setChanged();
            return copy;
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void removed(Player player) {
            super.removed(player);
            if (writer != null && !discard && box instanceof SimpleContainer sc) {
                try {
                    writer.accept(sc);
                } catch (Throwable t) {
                    DimSwap.LOGGER.error("DimSwap: saving inventory edit failed", t);
                }
            }
        }
    }

    /** A player's live inventory padded to 45 slots (the last four are filler). */
    static final class LiveInventory implements Container {
        private final Inventory inv;
        private final ItemStack filler = filler();

        LiveInventory(Inventory inv) { this.inv = inv; }

        @Override public int getContainerSize() { return 45; }
        @Override public boolean isEmpty() { return inv.isEmpty(); }
        @Override public ItemStack getItem(int i) { return i < INV_SLOTS ? inv.getItem(i) : filler; }
        @Override public ItemStack removeItem(int i, int n) { return i < INV_SLOTS ? inv.removeItem(i, n) : ItemStack.EMPTY; }
        @Override public ItemStack removeItemNoUpdate(int i) { return i < INV_SLOTS ? inv.removeItemNoUpdate(i) : ItemStack.EMPTY; }
        @Override public void setItem(int i, ItemStack s) { if (i < INV_SLOTS) inv.setItem(i, s); }
        @Override public void setChanged() { inv.setChanged(); }
        @Override public boolean stillValid(Player p) { return !inv.player.isRemoved(); }
        @Override public void clearContent() {}
    }
}
