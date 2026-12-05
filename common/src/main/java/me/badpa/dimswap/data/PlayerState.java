package me.badpa.dimswap.data;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.compat.CarryOnCompat;
import me.badpa.dimswap.compat.SlotCompat;
import me.badpa.dimswap.platform.Platform;
import me.badpa.dimswap.config.Config;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;

/**
 * A snapshot of a player's complete state, serializable to NBT.
 * Captures and applies all the bits we care about for cross-dimension isolation.
 */
public final class PlayerState {
    private final CompoundTag tag;

    private PlayerState(CompoundTag tag) {
        this.tag = tag;
    }

    public CompoundTag toNbt() { return tag; }

    /** The position saved with this snapshot (dimension + coords), or null if none. */
    @org.jetbrains.annotations.Nullable
    public SpawnPointStore.Spawn savedPosition() {
        if (!(tag.get("Pos") instanceof CompoundTag pos)) return null;
        net.minecraft.resources.Identifier rl = net.minecraft.resources.Identifier.tryParse(pos.getStringOr("Dim", ""));
        if (rl == null) return null;
        return new SpawnPointStore.Spawn(ResourceKey.create(Registries.DIMENSION, rl),
                pos.getDoubleOr("X", 0d), pos.getDoubleOr("Y", 0d), pos.getDoubleOr("Z", 0d),
                pos.getFloatOr("Yaw", 0f), pos.getFloatOr("Pitch", 0f));
    }
    public static PlayerState fromNbt(CompoundTag tag) { return new PlayerState(tag); }

    // ── Capture ──────────────────────────────────────────────────────────────

    public static PlayerState capture(ServerPlayer player, String group) {
        Config.SaveFlags flags = Config.saveForGroup(group);
        HolderLookup.Provider regs = player.registryAccess();
        CompoundTag t = new CompoundTag();

        // Vanilla main inventory (always saved — this is the core feature).
        // Serialize with registry access so DataComponents (enchantments, custom
        // names) round-trip correctly through the disk snapshot.
        ListTag inv = new ListTag();
        net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            net.minecraft.world.item.ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) {
                net.minecraft.nbt.CompoundTag slotTag = new net.minecraft.nbt.CompoundTag();
                slotTag.putByte("Slot", (byte) i);
                inv.add(ItemNbt.save(regs, stack, slotTag));
            }
        }
        t.put("Inventory", inv);
        t.putInt("SelectedItemSlot", player.getInventory().getSelectedSlot());

        if (flags.enderChest) {
            ListTag ec = ItemNbt.writeContainer(player.getEnderChestInventory(), regs);
            t.put("EnderItems", ec);
        }

        if (flags.xp) {
            t.putInt("XpLevel", player.experienceLevel);
            t.putFloat("XpP", player.experienceProgress);
            t.putInt("XpTotal", player.totalExperience);
        }

        if (flags.effects) {
            ListTag effects = new ListTag();
            for (MobEffectInstance effect : player.getActiveEffects()) {
                Tag enc = MobEffectInstance.CODEC.encodeStart(NbtOps.INSTANCE, effect).result().orElse(null);
                if (enc != null) effects.add(enc);
            }
            t.put("ActiveEffects", effects);
        }

        if (flags.food) {
            FoodData fd = player.getFoodData();
            CompoundTag food = new CompoundTag();
            food.putInt("foodLevel", fd.getFoodLevel());
            food.putFloat("foodSaturationLevel", fd.getSaturationLevel());
            t.put("Food", food);
        }

        if (flags.air)    t.putInt("Air", player.getAirSupply());
        if (flags.fire)   t.putInt("Fire", player.getRemainingFireTicks());
        if (flags.health) t.putFloat("Health", player.getHealth());
        if (flags.attributes) t.put("Attributes", AttributeSnapshot.save(player));

        if (flags.gamemode) {
            t.putString("GameMode", player.gameMode.getGameModeForPlayer().getName());
        }

        if (flags.position) {
            CompoundTag pos = new CompoundTag();
            pos.putString("Dim", player.level().dimension().identifier().toString());
            pos.putDouble("X", player.getX());
            pos.putDouble("Y", player.getY());
            pos.putDouble("Z", player.getZ());
            pos.putFloat("Yaw", player.getYRot());
            pos.putFloat("Pitch", player.getXRot());
            t.put("Pos", pos);
        }

        // Optional accessory-slot mods (per loader).
        for (SlotCompat sc : Platform.get().slotCompats()) {
            if (!sc.enabled(flags)) continue;
            try {
                Tag saved = sc.save(player);
                if (saved != null) t.put(sc.tagKey(), saved);
            } catch (Throwable th) {
                DimSwap.LOGGER.error("DimSwap: {} save failed (continuing without)", sc.tagKey(), th);
            }
        }

        // Optional Carry On: snapshot the block/entity the player is holding so it
        // stays with this group instead of riding along into the destination group.
        if (flags.carryOn && DimSwap.carryOnLoaded) {
            try {
                Tag carry = CarryOnCompat.save(player);
                if (carry != null) t.put("CarryOn", carry);
            } catch (Throwable th) {
                DimSwap.LOGGER.error("DimSwap: Carry On save failed (continuing without)", th);
            }
        }

        return new PlayerState(t);
    }

    /**
     * Build a snapshot-format compound from the vanilla top-level tags of a saved
     * player .dat. Used when mirroring an <em>offline</em> player whose live state
     * for the source group lives in the ordinary player NBT (i.e. they logged out in
     * that group, so no DimSwap snapshot was ever taken). Best-effort: copies the
     * fields that map cleanly (inventory, ender chest, XP, food, air/fire, health,
     * effects, gamemode). Position is intentionally omitted so the mirrored player
     * keeps their arrival coordinates in the cloned dimension.
     */
    public static CompoundTag synthesizeFromVanilla(CompoundTag root) {
        CompoundTag t = new CompoundTag();
        if ((root.get("Inventory") instanceof net.minecraft.nbt.ListTag)) {
            t.put("Inventory", root.getListOrEmpty("Inventory").copy());
        }
        if (root.contains("SelectedItemSlot")) t.putInt("SelectedItemSlot", root.getIntOr("SelectedItemSlot", 0));
        if ((root.get("EnderItems") instanceof net.minecraft.nbt.ListTag)) {
            t.put("EnderItems", root.getListOrEmpty("EnderItems").copy());
        }
        if (root.contains("XpLevel")) t.putInt("XpLevel", root.getIntOr("XpLevel", 0));
        if (root.contains("XpP"))     t.putFloat("XpP", root.getFloatOr("XpP", 0f));
        if (root.contains("XpTotal")) t.putInt("XpTotal", root.getIntOr("XpTotal", 0));
        if ((root.get("active_effects") instanceof net.minecraft.nbt.ListTag)) {
            t.put("ActiveEffects", root.getListOrEmpty("active_effects").copy());
        }
        if (root.contains("foodLevel")) {
            CompoundTag food = new CompoundTag();
            food.putInt("foodLevel", root.getIntOr("foodLevel", 0));
            food.putFloat("foodSaturationLevel", root.getFloatOr("foodSaturationLevel", 0f));
            food.putFloat("foodExhaustionLevel", root.getFloatOr("foodExhaustionLevel", 0f));
            t.put("Food", food);
        }
        if (root.contains("Air"))    t.putInt("Air", root.getIntOr("Air", 0));
        if (root.contains("Fire"))   t.putInt("Fire", root.getIntOr("Fire", 0));
        if (root.contains("Health")) t.putFloat("Health", root.getFloatOr("Health", 0f));
        if (root.contains("playerGameType")) {
            t.putString("GameMode", GameType.byId(root.getIntOr("playerGameType", 0)).getName());
        }
        return t;
    }

    // ── Apply ────────────────────────────────────────────────────────────────

    public void apply(ServerPlayer player, String group) {
        apply(player, group, true);
    }

    /**
     * @param restorePosition when false, the saved {@code Pos} is NOT re-applied.
     *        Used when a ReturnContext or an explicit teleport target has already
     *        placed the player, so the group snapshot's own position must not
     *        yank them away.
     */
    public void apply(ServerPlayer player, String group, boolean restorePosition) {
        Config.SaveFlags flags = Config.saveForGroup(group);
        HolderLookup.Provider regs = player.registryAccess();

        // Wipe live state first to ensure a clean slate. Attributes are only reset when this
        // snapshot has them (older snapshots don't: keep the live values rather than lose them).
        wipe(player, group, tag.get("Attributes") instanceof net.minecraft.nbt.ListTag);

        if ((tag.get("Inventory") instanceof net.minecraft.nbt.ListTag)) {
            net.minecraft.nbt.ListTag invList = tag.getListOrEmpty("Inventory");
            net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
            for (int i = 0; i < invList.size(); i++) {
                net.minecraft.nbt.CompoundTag slotTag = invList.getCompoundOrEmpty(i);
                int slot = slotTag.getByteOr("Slot", (byte) 0) & 255;
                ItemNbt.parse(regs, slotTag).ifPresent(stack -> {
                    if (slot < inventory.getContainerSize()) {
                        inventory.setItem(slot, stack);
                    }
                });
            }
        }
        if ((tag.get("SelectedItemSlot") instanceof net.minecraft.nbt.NumericTag)) {
            player.getInventory().setSelectedSlot(Math.max(0, Math.min(8, tag.getIntOr("SelectedItemSlot", 0))));
            // The server-side field alone doesn't reach the client. Without this packet the
            // client keeps its old hotbar slot while the server uses the restored one, so
            // right-click/place acts on a different (often empty) stack and gets rejected.
            player.connection.send(new ClientboundSetHeldSlotPacket(player.getInventory().getSelectedSlot()));
        }

        if (flags.enderChest && (tag.get("EnderItems") instanceof net.minecraft.nbt.ListTag)) {
            ItemNbt.readContainer(player.getEnderChestInventory(), tag.getListOrEmpty("EnderItems"), regs);
        }

        if (flags.xp) {
            if (tag.contains("XpLevel"))   player.experienceLevel    = tag.getIntOr("XpLevel", 0);
            if (tag.contains("XpP"))       player.experienceProgress = tag.getFloatOr("XpP", 0f);
            if (tag.contains("XpTotal"))   player.totalExperience    = tag.getIntOr("XpTotal", 0);
        }

        if (flags.effects && (tag.get("ActiveEffects") instanceof net.minecraft.nbt.ListTag)) {
            for (Tag t : tag.getListOrEmpty("ActiveEffects")) {
                MobEffectInstance.CODEC.parse(NbtOps.INSTANCE, t).result().ifPresent(player::addEffect);
            }
        }

        if (flags.food && (tag.get("Food") instanceof CompoundTag)) {
            CompoundTag food = tag.getCompoundOrEmpty("Food");
            FoodData fd = player.getFoodData();
            if (food.contains("foodLevel"))            fd.setFoodLevel(food.getIntOr("foodLevel", 0));
            if (food.contains("foodSaturationLevel"))  fd.setSaturation(food.getFloatOr("foodSaturationLevel", 0f));
        }

        if (flags.air  && tag.contains("Air"))    player.setAirSupply(tag.getIntOr("Air", 0));
        if (flags.fire && tag.contains("Fire"))   player.setRemainingFireTicks(tag.getIntOr("Fire", 0));
        // Attributes before health, so a raised max health can hold the restored value.
        if (flags.attributes && tag.contains("Attributes")) {
            try { AttributeSnapshot.load(player, tag.get("Attributes")); }
            catch (Throwable th) { DimSwap.LOGGER.error("DimSwap: attribute restore failed", th); }
        }
        if (flags.health && tag.contains("Health")) player.setHealth(tag.getFloatOr("Health", 0f));

        if (flags.gamemode && (tag.get("GameMode") instanceof net.minecraft.nbt.StringTag)) {
            GameType gm = GameType.byName(tag.getStringOr("GameMode", ""), GameType.SURVIVAL);
            player.setGameMode(gm);
        }

        for (SlotCompat sc : Platform.get().slotCompats()) {
            if (!sc.enabled(flags) || !tag.contains(sc.tagKey())) continue;
            try { sc.load(player, tag.get(sc.tagKey())); }
            catch (Throwable th) { DimSwap.LOGGER.error("DimSwap: {} load failed", sc.tagKey(), th); }
        }

        // Carry On: restore this group's carried payload. If none was saved, wipe()
        // above already cleared whatever the player was holding, so nothing leaks in.
        if (flags.carryOn && DimSwap.carryOnLoaded && tag.contains("CarryOn")) {
            try {
                CarryOnCompat.load(player, tag.get("CarryOn"));
            } catch (Throwable th) {
                DimSwap.LOGGER.error("DimSwap: Carry On load failed", th);
            }
        }

        // Full inventory resync: the restore ran mid dimension change, so push the
        // authoritative contents rather than relying on incremental slot diffs.
        player.inventoryMenu.sendAllDataToRemote();

        // Teleport to saved position (player is already in the new dim — just move them within it)
        if (restorePosition && flags.position && (tag.get("Pos") instanceof CompoundTag)) {
            CompoundTag pos = tag.getCompoundOrEmpty("Pos");
            String dimStr = pos.getStringOr("Dim", "");
            Identifier rl = Identifier.tryParse(dimStr);
            if (rl != null) {
                ResourceKey<Level> targetDim = ResourceKey.create(Registries.DIMENSION, rl);
                if (player.level().dimension().equals(targetDim)) {
                    player.connection.teleport(
                            pos.getDoubleOr("X", 0d), pos.getDoubleOr("Y", 0d), pos.getDoubleOr("Z", 0d),
                            pos.getFloatOr("Yaw", 0f), pos.getFloatOr("Pitch", 0f)
                    );
                }
            }
        }
    }

    // ── Wipe ─────────────────────────────────────────────────────────────────

    /**
     * Clear all swappable state on the player. Used when entering a group for the
     * first time, or as a defensive fallback when restore fails.
     */
    public static void wipe(ServerPlayer player, String group) {
        wipe(player, group, true);
    }

    private static void wipe(ServerPlayer player, String group, boolean resetAttributes) {
        Config.SaveFlags flags = Config.saveForGroup(group);

        player.getInventory().clearContent();
        player.containerMenu.broadcastChanges();
        player.getInventory().setChanged();

        if (flags.enderChest) {
            player.getEnderChestInventory().clearContent();
        }

        if (flags.xp) {
            player.experienceLevel = 0;
            player.experienceProgress = 0f;
            player.totalExperience = 0;
        }

        if (flags.effects) {
            player.removeAllEffects();
        }

        if (flags.food) {
            FoodData fd = player.getFoodData();
            fd.setFoodLevel(20);
            fd.setSaturation(5f);
        }

        if (flags.air)    player.setAirSupply(player.getMaxAirSupply());
        if (flags.fire)   player.setRemainingFireTicks(0);
        if (flags.attributes && resetAttributes) {
            try { AttributeSnapshot.reset(player); }
            catch (Throwable th) { DimSwap.LOGGER.error("DimSwap: attribute reset failed", th); }
        }
        if (flags.health) player.setHealth(player.getMaxHealth());

        for (SlotCompat sc : Platform.get().slotCompats()) {
            if (!sc.enabled(flags)) continue;
            try { sc.clear(player); }
            catch (Throwable th) { DimSwap.LOGGER.error("DimSwap: {} wipe failed", sc.tagKey(), th); }
        }

        if (flags.carryOn && DimSwap.carryOnLoaded) {
            try { CarryOnCompat.clear(player); }
            catch (Throwable th) { DimSwap.LOGGER.error("DimSwap: Carry On wipe failed", th); }
        }
    }
}
