package me.badpa.dimswap.events;

import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.config.GroupExtras;
import me.badpa.dimswap.data.WorldPoints;
import me.badpa.dimswap.perm.Perms;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sign portals. Write a sign with {@code [DimSwap]} on the first line and a target on the second:
 * <ul>
 *   <li>{@code anchor:<name>} or just {@code <name>} of an anchor</li>
 *   <li>{@code group:<group>} or just {@code <group>}: where the player last was in that group</li>
 *   <li>{@code spawn}: the spawn of the group the player is in; {@code spawn:<dimension>} that dimension's spawn</li>
 * </ul>
 * Creating one needs {@code dimswap.sign.create} (op 2); the sign is then styled and waxed. Using it
 * needs {@code dimswap.sign.use} (everyone by default); group access rules still apply.
 */
public final class SignPortals {
    private SignPortals() {}

    public static final String HEADER = "[DimSwap]";
    private static final Map<UUID, Long> cooldown = new ConcurrentHashMap<>();

    @FunctionalInterface
    interface Dest { boolean go(ServerPlayer p); }

    private static SignText line0(SignText text, Component line) {
        return text.asMutable().setLine(0, line).asImmutable();
    }

    private static boolean isHeader(String line) {
        return line.trim().equalsIgnoreCase(HEADER);
    }

    public static void onWritten(ServerPlayer p, SignBlockEntity sign, SignTextSlot front) {
        if (!GroupExtras.signs()) return;
        SignText text = sign.getText(front);
        if (!isHeader(text.getMessages(false).get(0).getString())) return;
        if (!Perms.check(p.createCommandSourceStack(), "dimswap.sign.create", 2)) {
            sign.setText(line0(text, Component.literal("[no permission]").withStyle(ChatFormatting.DARK_RED)), front);
            p.sendSystemMessage(Component.literal("You may not create DimSwap signs.").withStyle(ChatFormatting.RED));
            return;
        }
        String target = text.getMessages(false).get(1).getString().trim();
        if (resolve(p.level().getServer(), target) == null) {
            sign.setText(line0(text, Component.literal(HEADER).withStyle(ChatFormatting.DARK_RED)), front);
            p.sendSystemMessage(Component.literal("Unknown sign target '" + target + "'. Use anchor:<name>, group:<group>, spawn or spawn:<dimension>.")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        sign.setText(line0(text, Component.literal(HEADER).withStyle(ChatFormatting.DARK_BLUE, ChatFormatting.BOLD)), front);
        sign.setWaxed(true);
        sign.setChanged();
        Level level = sign.getLevel();
        if (level != null) level.sendBlockUpdated(sign.getBlockPos(), sign.getBlockState(), sign.getBlockState(), 3);
        p.sendSystemMessage(Component.literal("DimSwap sign created → " + target).withStyle(ChatFormatting.GREEN));
    }

    /** @return true if this was a DimSwap sign (the click is consumed). */
    public static boolean use(ServerPlayer p, SignBlockEntity sign) {
        if (!GroupExtras.signs() || !sign.isWaxed()) return false;
        SignTextSlot facing = sign.getSlotPlayerIsFacing(p);
        SignText text = sign.getText(facing);
        if (!isHeader(text.getMessages(false).get(0).getString())) {
            // one-sided signs: clicking the blank back still works
            text = sign.getText(facing == SignTextSlot.FRONT ? SignTextSlot.BACK : SignTextSlot.FRONT);
            if (!isHeader(text.getMessages(false).get(0).getString())) return false;
        }
        long now = System.currentTimeMillis();
        Long last = cooldown.get(p.getUUID());
        if (last != null && now - last < 1000) return true;
        cooldown.values().removeIf(t -> now - t >= 1000);
        cooldown.put(p.getUUID(), now);
        if (!Perms.check(p.createCommandSourceStack(), "dimswap.sign.use", 0)) {
            p.sendSystemMessage(Component.literal("You may not use DimSwap signs.").withStyle(ChatFormatting.RED));
            return true;
        }
        String target = text.getMessages(false).get(1).getString().trim();
        Dest d = resolve(p.level().getServer(), target);
        if (d == null) {
            p.sendSystemMessage(Component.literal("This sign's target '" + target + "' no longer exists.").withStyle(ChatFormatting.RED));
            return true;
        }
        d.go(p);
        return true;
    }

    @Nullable
    static Dest resolve(MinecraftServer server, String raw) {
        String t = raw.trim();
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.equals("spawn")) {
            return p -> {
                WorldPoints.Point s = Teleports.groupSpawn(p.level().getServer(), Config.groupForDim(p.level().dimension()));
                return s != null && Teleports.to(p, p.level().getServer(), s);
            };
        }
        if (lower.startsWith("spawn:")) {
            Identifier rl = Identifier.tryParse(t.substring(6));
            if (rl == null) return null;
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, rl);
            if (server.getLevel(key) == null) return null;
            return p -> {
                ServerLevel lvl = p.level().getServer().getLevel(key);
                return lvl != null && Teleports.to(p, p.level().getServer(), WorldPoints.effectiveSpawn(lvl));
            };
        }
        if (lower.startsWith("anchor:")) return anchorDest(t.substring(7));
        if (t.startsWith("group:")) return groupDest(t.substring(6));
        Dest a = anchorDest(t);
        return a != null ? a : groupDest(t);
    }

    @Nullable
    private static Dest anchorDest(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (WorldPoints.anchor(n) == null) return null;
        return p -> {
            WorldPoints.Anchor a = WorldPoints.anchor(n);
            return a != null && Teleports.to(p, p.level().getServer(), a.point());
        };
    }

    @Nullable
    private static Dest groupDest(String group) {
        if (!Config.groups().containsKey(group)) return null;
        return p -> {
            if (group.equals(Config.groupForDim(p.level().dimension()))) {
                p.sendSystemMessage(Component.literal("You're already in " + Teleports.groupLabel(group) + "."));
                return false;
            }
            return Teleports.toGroup(p, group);
        };
    }
}
