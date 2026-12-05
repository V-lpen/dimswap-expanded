package me.badpa.dimswap.events;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.config.GroupExtras;
import me.badpa.dimswap.data.PlayerState;
import me.badpa.dimswap.data.StateStore;
import me.badpa.dimswap.data.WorldPoints;
import me.badpa.dimswap.perm.Perms;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * DimSwap's own teleports (aliases, spawn, anchors, signs, evacuations) and the group access
 * check every cross-group move goes through.
 */
public final class Teleports {
    private Teleports() {}

    /** Players DimSwap is moving right now: their travel is not treated as a raw portal. */
    private static final Set<UUID> managed = ConcurrentHashMap.newKeySet();
    /** Players DimSwap is evacuating (world unload/delete, denied login): access checks are skipped. */
    private static final Set<UUID> forced = ConcurrentHashMap.newKeySet();

    public static boolean isManaged(ServerPlayer p) { return managed.contains(p.getUUID()); }

    public static boolean isForced(ServerPlayer p) { return forced.contains(p.getUUID()); }

    /** Run a DimSwap-initiated dimension change, flagged managed for the duration. */
    public static void managedChange(ServerPlayer p, TeleportTransition t) {
        managed.add(p.getUUID());
        try {
            p.teleport(t);
        } finally {
            managed.remove(p.getUUID());
        }
    }

    /** Like {@link #managedChange} but also bypasses group access rules. */
    public static void forcedChange(ServerPlayer p, TeleportTransition t) {
        forced.add(p.getUUID());
        try {
            managedChange(p, t);
        } finally {
            forced.remove(p.getUUID());
        }
    }

    /**
     * Move {@code p} to an exact spot, in the same dimension or another.
     *
     * @return true if the player ended up in {@code level} (false if the access check refused)
     */
    public static boolean to(ServerPlayer p, ServerLevel level, Vec3 pos, float yaw, float pitch) {
        if (p.level() == level) {
            p.teleportTo(level, pos.x, pos.y, pos.z, java.util.Set.of(), yaw, pitch, false);
            return true;
        }
        managedChange(p, new TeleportTransition(level, pos, Vec3.ZERO, yaw, pitch, TeleportTransition.DO_NOTHING));
        return p.level() == level;
    }

    public static boolean to(ServerPlayer p, MinecraftServer server, WorldPoints.Point point) {
        ServerLevel level = server.getLevel(point.dim());
        if (level == null) {
            p.sendSystemMessage(Component.literal("Dimension " + point.dim().identifier() + " is not loaded.").withStyle(ChatFormatting.RED));
            return false;
        }
        return to(p, level, point.pos(), point.yaw(), point.pitch());
    }

    /** Send the player to the overworld spawn regardless of access rules (world going away). */
    public static void evacuate(ServerPlayer p, MinecraftServer server) {
        ServerLevel over = server.overworld();
        WorldPoints.Point s = WorldPoints.effectiveSpawn(over);
        forcedChange(p, new TeleportTransition(over, s.pos(), Vec3.ZERO, s.yaw(), s.pitch(), TeleportTransition.DO_NOTHING));
    }

    /**
     * Where {@code group}'s spawn is: the spawn of the group's home dimension (its {@code setspawn}
     * point or world spawn). Null if the group has no loaded dimension.
     */
    @Nullable
    public static WorldPoints.Point groupSpawn(MinecraftServer server, String group) {
        ResourceKey<Level> home = GroupExtras.home(group);
        ServerLevel level = home == null ? null : server.getLevel(home);
        if (level == null) {
            var dims = Config.groups().get(group);
            if (dims != null) for (ResourceKey<Level> d : dims) {
                level = server.getLevel(d);
                if (level != null) break;
            }
        }
        return level == null ? null : WorldPoints.effectiveSpawn(level);
    }

    /** The spawn {@code /dimswap spawn} uses for a player: this dimension's if set, else the group's. */
    @Nullable
    public static WorldPoints.Point spawnFor(ServerPlayer p) {
        WorldPoints.Point own = WorldPoints.spawn(p.level().dimension());
        if (own != null) return own;
        return groupSpawn(p.level().getServer(), Config.groupForDim(p.level().dimension()));
    }

    /**
     * Go to {@code group}: where the player last was in it (its snapshot position), else the group
     * spawn. Used by group aliases and signs.
     */
    public static boolean toGroup(ServerPlayer p, String group) {
        MinecraftServer server = p.level().getServer();
        PlayerState saved = StateStore.load(p, group);
        var pos = saved == null ? null : saved.savedPosition();
        if (pos != null && group.equals(Config.groupForDim(pos.dimension()))) {
            ServerLevel lvl = server.getLevel(pos.dimension());
            if (lvl != null) return to(p, lvl, new Vec3(pos.x(), pos.y(), pos.z()), pos.yaw(), pos.pitch());
        }
        WorldPoints.Point s = groupSpawn(server, group);
        if (s == null) {
            p.sendSystemMessage(Component.literal("Group '" + group + "' has no loaded dimension.").withStyle(ChatFormatting.RED));
            return false;
        }
        return to(p, server, s);
    }

    // ── access ───────────────────────────────────────────────────────────────

    /** Null if {@code p} may enter {@code group}, else the reason to show them. */
    @Nullable
    public static String denyReason(ServerPlayer p, String group) {
        GroupExtras.Access a = GroupExtras.access(group);
        if (a == null || !a.restricted()) return null;
        if (bypasses(p)) return null;
        String deny = a.denyMessage() != null ? a.denyMessage() : "You can't enter " + groupLabel(group) + ".";
        if (a.permission()) {
            Boolean lp = Perms.luckPerms(p, "dimswap.access." + group);
            boolean ok = lp != null ? lp : Perms.hasOp(p, a.permissionLevel());
            if (!ok) return deny;
        }
        if (!a.whitelist().isEmpty() && !a.whitelist().contains(p.getGameProfile().name().toLowerCase(Locale.ROOT))) {
            return deny;
        }
        if (a.maxPlayers() > 0) {
            int n = 0;
            for (ServerPlayer o : p.level().getServer().getPlayerList().getPlayers()) {
                if (o != p && group.equals(Config.groupForDim(o.level().dimension()))) n++;
            }
            if (n >= a.maxPlayers()) return groupLabel(group) + " is full (" + a.maxPlayers() + " players).";
        }
        return null;
    }

    private static boolean bypasses(ServerPlayer p) {
        Boolean lp = Perms.luckPerms(p, "dimswap.access.bypass");
        return lp != null ? lp : Perms.hasOp(p, 4);
    }

    /** Plain-text label of a group: its display name without colour codes, else its name. */
    public static String groupLabel(String group) {
        String dn = GroupExtras.displayName(group);
        return dn == null ? group : DisplayNames.strip(dn);
    }

    /** Called on login: a player standing in a group they may no longer enter is moved out. */
    public static void enforceOnLogin(ServerPlayer p) {
        String group = Config.groupForDim(p.level().dimension());
        String why = denyReason(p, group);
        if (why == null) return;
        MinecraftServer server = p.level().getServer();
        server.schedule(new net.minecraft.server.TickTask(server.getTickCount() + 1, () -> {
            if (p.hasDisconnected()) return;
            String target = Config.groupForDim(Level.OVERWORLD);
            DimSwap.LOGGER.info("DimSwap: {} may not be in group '{}' — moving them to '{}'",
                    p.getName().getString(), group, target);
            WorldPoints.Point s = groupSpawn(server, target);
            ServerLevel lvl = s == null ? server.overworld() : server.getLevel(s.dim());
            if (lvl == null) lvl = server.overworld();
            Vec3 pos = s == null ? Vec3.atBottomCenterOf(lvl.getRespawnData().pos()) : s.pos();
            forcedChange(p, new TeleportTransition(lvl, pos, Vec3.ZERO, 0f, 0f, TeleportTransition.DO_NOTHING));
            p.sendSystemMessage(Component.literal(why).withStyle(ChatFormatting.RED));
        }));
    }
}
