package me.badpa.dimswap.data;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;

import java.util.Optional;

/**
 * The {@code attributes} save flag: max health (and every other attribute) base values plus
 * permanent modifiers, as vanilla stores them in the player file. Transient modifiers (from
 * effects, held items, armour) are left alone; they come back with the effects and items.
 */
public final class AttributeSnapshot {
    private AttributeSnapshot() {}

    public static Tag save(ServerPlayer p) {
        return p.getAttributes().save();
    }

    /** Back to a fresh player's values: permanent modifiers removed, base values reset. */
    public static void reset(ServerPlayer p) {
        for (Tag t : p.getAttributes().save()) {
            if (!(t instanceof CompoundTag c)) continue;
            AttributeInstance inst = instance(p, c.getString("id"));
            if (inst == null) continue;
            for (Tag m : c.getList("modifiers", Tag.TAG_COMPOUND)) {
                ResourceLocation id = ResourceLocation.tryParse(((CompoundTag) m).getString("id"));
                if (id != null) inst.removeModifier(id);
            }
            Holder<Attribute> attr = inst.getAttribute();
            double base;
            try {
                base = DefaultAttributes.getSupplier(EntityType.PLAYER).getBaseValue(attr);
            } catch (Exception e) {
                base = attr.value().getDefaultValue();
            }
            inst.setBaseValue(base);
        }
        clampHealth(p);
    }

    /** Apply a snapshot; the caller has already {@link #reset} the player (PlayerState.wipe). */
    public static void load(ServerPlayer p, Tag saved) {
        if (saved instanceof ListTag list) p.getAttributes().load(list);
        clampHealth(p);
    }

    private static AttributeInstance instance(ServerPlayer p, String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return null;
        Optional<Holder.Reference<Attribute>> h = BuiltInRegistries.ATTRIBUTE.getHolder(rl);
        return h.map(p::getAttribute).orElse(null);
    }

    private static void clampHealth(ServerPlayer p) {
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }
}
