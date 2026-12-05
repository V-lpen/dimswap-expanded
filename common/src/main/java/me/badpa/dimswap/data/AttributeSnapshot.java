package me.badpa.dimswap.data;

import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;

import java.util.List;

/**
 * The {@code attributes} save flag: max health (and every other attribute) base values plus
 * permanent modifiers, as vanilla stores them in the player file. Transient modifiers (from
 * effects, held items, armour) are left alone; they come back with the effects and items.
 */
public final class AttributeSnapshot {
    private AttributeSnapshot() {}

    public static Tag save(ServerPlayer p) {
        return AttributeInstance.Packed.LIST_CODEC
                .encodeStart(p.registryAccess().createSerializationContext(NbtOps.INSTANCE), p.getAttributes().pack())
                .result().orElse(new ListTag());
    }

    /** Back to a fresh player's values: permanent modifiers removed, base values reset. */
    public static void reset(ServerPlayer p) {
        for (AttributeInstance.Packed packed : p.getAttributes().pack()) {
            AttributeInstance inst = p.getAttribute(packed.attribute());
            if (inst == null) continue;
            for (AttributeModifier m : packed.modifiers()) inst.removeModifier(m.id());
            double base;
            try {
                base = DefaultAttributes.getSupplier(EntityTypes.PLAYER).getBaseValue(packed.attribute());
            } catch (Exception e) {
                base = packed.attribute().value().getDefaultValue();
            }
            inst.setBaseValue(base);
        }
        clampHealth(p);
    }

    /** Apply a snapshot; the caller has already {@link #reset} the player (PlayerState.wipe). */
    public static void load(ServerPlayer p, Tag saved) {
        List<AttributeInstance.Packed> list = AttributeInstance.Packed.LIST_CODEC
                .parse(p.registryAccess().createSerializationContext(NbtOps.INSTANCE), saved)
                .result().orElse(List.of());
        p.getAttributes().apply(list);
        clampHealth(p);
    }

    private static void clampHealth(ServerPlayer p) {
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }
}
