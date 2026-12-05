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
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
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
        if (!tag.contains("Pos", Tag.TAG_COMPOUND)) return null;
        CompoundTag pos = tag.getCompound("Pos");
        ResourceLocation rl = ResourceLocation.tryParse(pos.getString("Dim"));
        if (rl == null) return null;
        return new SpawnPointStore.Spawn(ResourceKey.create(Registries.DIMENSION, rl),
                pos.getDouble("X"), pos.getDouble("Y"), pos.getDouble("Z"),
                pos.getFloat("Yaw"), pos.getFloat("Pitch"));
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
                inv.add(stack.save(regs, slotTag));
            }
        }
        t.put("Inventory", inv);
        t.putInt("SelectedItemSlot", player.getInventory().selected);

        if (flags.enderChest) {
            ListTag ec = player.getEnderChestInventory().createTag(regs);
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
            food.putFloat("foodExhaustionLevel", fd.getExhaustionLevel());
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
            pos.putString("Dim", player.level().dimension().location().toString());
            pos.putDouble("X", player.getX());
            pos.putDouble("Y", player.getY());
            pos.putDouble("Z", player.getZ());
            pos.putFloat("Yaw", player.getYRot());
            pos.putFloat("Pitch", player.getXRot());
            t.put("Pos", pos);
        }

        // Optional accessory-slot mods (Trinkets / Accessories / Curios, per loader).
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
        if (root.contains("Inventory", Tag.TAG_LIST)) {
            t.put("Inventory", root.getList("Inventory", Tag.TAG_COMPOUND).copy());
        }
        if (root.contains("SelectedItemSlot")) t.putInt("SelectedItemSlot", root.getInt("SelectedItemSlot"));
        if (root.contains("EnderItems", Tag.TAG_LIST)) {
            t.put("EnderItems", root.getList("EnderItems", Tag.TAG_COMPOUND).copy());
        }
        if (root.contains("XpLevel")) t.putInt("XpLevel", root.getInt("XpLevel"));
        if (root.contains("XpP"))     t.putFloat("XpP", root.getFloat("XpP"));
        if (root.contains("XpTotal")) t.putInt("XpTotal", root.getInt("XpTotal"));
        if (root.contains("active_effects", Tag.TAG_LIST)) {
            t.put("ActiveEffects", root.getList("active_effects", Tag.TAG_COMPOUND).copy());
        }
        if (root.contains("foodLevel")) {
            CompoundTag food = new CompoundTag();
            food.putInt("foodLevel", root.getInt("foodLevel"));
            food.putFloat("foodSaturationLevel", root.getFloat("foodSaturationLevel"));
            food.putFloat("foodExhaustionLevel", root.getFloat("foodExhaustionLevel"));
            t.put("Food", food);
        }
        if (root.contains("Air"))    t.putInt("Air", root.getInt("Air"));
        if (root.contains("Fire"))   t.putInt("Fire", root.getInt("Fire"));
        if (root.contains("Health")) t.putFloat("Health", root.getFloat("Health"));
        if (root.contains("playerGameType")) {
            t.putString("GameMode", GameType.byId(root.getInt("playerGameType")).getName());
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
        wipe(player, group, tag.contains("Attributes", Tag.TAG_LIST));

        if (tag.contains("Inventory", Tag.TAG_LIST)) {
            net.minecraft.nbt.ListTag invList = tag.getList("Inventory", Tag.TAG_COMPOUND);
            net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
            for (int i = 0; i < invList.size(); i++) {
                net.minecraft.nbt.CompoundTag slotTag = invList.getCompound(i);
                int slot = slotTag.getByte("Slot") & 255;
                net.minecraft.world.item.ItemStack.parse(regs, slotTag).ifPresent(stack -> {
                    if (slot < inventory.getContainerSize()) {
                        inventory.setItem(slot, stack);
                    }
                });
            }
        }
        if (tag.contains("SelectedItemSlot", Tag.TAG_INT)) {
            player.getInventory().selected = Math.max(0, Math.min(8, tag.getInt("SelectedItemSlot")));
            // The server-side field alone doesn't reach the client. Without this packet the
            // client keeps its old hotbar slot while the server uses the restored one, so
            // right-click/place acts on a different (often empty) stack and gets rejected.
            player.connection.send(new ClientboundSetCarriedItemPacket(player.getInventory().selected));
        }

        if (flags.enderChest && tag.contains("EnderItems", Tag.TAG_LIST)) {
            player.getEnderChestInventory().fromTag(tag.getList("EnderItems", Tag.TAG_COMPOUND), regs);
        }

        if (flags.xp) {
            if (tag.contains("XpLevel"))   player.experienceLevel    = tag.getInt("XpLevel");
            if (tag.contains("XpP"))       player.experienceProgress = tag.getFloat("XpP");
            if (tag.contains("XpTotal"))   player.totalExperience    = tag.getInt("XpTotal");
        }

        if (flags.effects && tag.contains("ActiveEffects", Tag.TAG_LIST)) {
            for (Tag t : tag.getList("ActiveEffects", Tag.TAG_COMPOUND)) {
                MobEffectInstance.CODEC.parse(NbtOps.INSTANCE, t).result().ifPresent(player::addEffect);
            }
        }

        if (flags.food && tag.contains("Food", Tag.TAG_COMPOUND)) {
            CompoundTag food = tag.getCompound("Food");
            FoodData fd = player.getFoodData();
            if (food.contains("foodLevel"))            fd.setFoodLevel(food.getInt("foodLevel"));
            if (food.contains("foodSaturationLevel"))  fd.setSaturation(food.getFloat("foodSaturationLevel"));
            if (food.contains("foodExhaustionLevel"))  fd.setExhaustion(food.getFloat("foodExhaustionLevel"));
        }

        if (flags.air  && tag.contains("Air"))    player.setAirSupply(tag.getInt("Air"));
        if (flags.fire && tag.contains("Fire"))   player.setRemainingFireTicks(tag.getInt("Fire"));
        // Attributes before health, so a raised max health can hold the restored value.
        if (flags.attributes && tag.contains("Attributes", Tag.TAG_LIST)) {
            try { AttributeSnapshot.load(player, tag.get("Attributes")); }
            catch (Throwable th) { DimSwap.LOGGER.error("DimSwap: attribute restore failed", th); }
        }
        if (flags.health && tag.contains("Health")) player.setHealth(tag.getFloat("Health"));

        if (flags.gamemode && tag.contains("GameMode", Tag.TAG_STRING)) {
            GameType gm = GameType.byName(tag.getString("GameMode"), GameType.SURVIVAL);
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
        if (restorePosition && flags.position && tag.contains("Pos", Tag.TAG_COMPOUND)) {
            CompoundTag pos = tag.getCompound("Pos");
            String dimStr = pos.getString("Dim");
            ResourceLocation rl = ResourceLocation.tryParse(dimStr);
            if (rl != null) {
                ResourceKey<Level> targetDim = ResourceKey.create(Registries.DIMENSION, rl);
                if (player.level().dimension().equals(targetDim)) {
                    player.connection.teleport(
                            pos.getDouble("X"), pos.getDouble("Y"), pos.getDouble("Z"),
                            pos.getFloat("Yaw"), pos.getFloat("Pitch")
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
            fd.setExhaustion(0f);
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
