package me.badpa.dimswap.perm;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Command permissions: LuckPerms or FTB Ranks when installed, vanilla op levels otherwise.
 *
 * <p>A player's LuckPerms value for a node wins when it is explicitly set (true or false).
 * When the node is undefined for them, or LuckPerms isn't installed, or the command source
 * isn't a player (console, command blocks), the command's normal op level decides. So
 * installing LuckPerms never locks anyone out until a node is actually set.
 *
 * <p>LuckPerms is reached through its public API by reflection, so DimSwap has no hard
 * dependency on it and the same code serves both loaders. Nodes:
 * {@code dimswap.command.<sub>} (go, reload, status, reset, clone, import, world, gamemode,
 * difficulty, gamerule, editor, advancements, border) and {@code dimswap.alias.<name>}.
 */
public final class Perms {
    private Perms() {}

    private static boolean tried;
    private static boolean available;
    private static Method providerGet, getUserManager, getUser, getCachedData, getPermissionData, checkPermission;

    /** @return true if {@code src} may use the command guarded by {@code node}; {@code opLevel} is the fallback. */
    public static boolean check(CommandSourceStack src, String node, int opLevel) {
        ServerPlayer player = src.getPlayer();
        if (player != null) {
            Boolean r = explicit(player, node);
            if (r != null) return r;
        }
        return Commands.hasPermission(opCheck(opLevel)).test(src);
    }

    /** True if the player has at least this op level (ignores LuckPerms). */
    public static boolean hasOp(ServerPlayer player, int level) {
        return Commands.hasPermission(opCheck(Math.max(0, Math.min(4, level)))).test(player.createCommandSourceStack());
    }

    /** Same as {@link #check(CommandSourceStack, String, int)} for a player. */
    public static boolean check(ServerPlayer player, String node, int opLevel) {
        Boolean r = explicit(player, node);
        if (r != null) return r;
        return hasOp(player, opLevel);
    }

    /** A value explicitly set for the player: LuckPerms first, then FTB Ranks; null when neither sets it. */
    @Nullable
    public static Boolean explicit(ServerPlayer player, String node) {
        if (luckPermsAvailable()) {
            Boolean r = lookup(player.getUUID(), node);
            if (r != null) return r;
        }
        return FtbRanksCompat.lookup(player, node);
    }

    /** Result for a player ignoring op levels: true/false if LuckPerms has a value, else null. */
    @Nullable
    public static Boolean luckPerms(ServerPlayer player, String node) {
        return luckPermsAvailable() ? lookup(player.getUUID(), node) : null;
    }

    public static boolean luckPermsAvailable() {
        if (!tried) {
            tried = true;
            try {
                if (Platform.get().isModLoaded("luckperms")) {
                    Class<?> provider = Class.forName("net.luckperms.api.LuckPermsProvider");
                    Class<?> api = Class.forName("net.luckperms.api.LuckPerms");
                    Class<?> userManager = Class.forName("net.luckperms.api.model.user.UserManager");
                    Class<?> user = Class.forName("net.luckperms.api.model.user.User");
                    Class<?> cached = Class.forName("net.luckperms.api.cacheddata.CachedDataManager");
                    Class<?> permData = Class.forName("net.luckperms.api.cacheddata.CachedPermissionData");
                    providerGet = provider.getMethod("get");
                    getUserManager = api.getMethod("getUserManager");
                    getUser = userManager.getMethod("getUser", UUID.class);
                    getCachedData = user.getMethod("getCachedData");
                    getPermissionData = cached.getMethod("getPermissionData");
                    checkPermission = permData.getMethod("checkPermission", String.class);
                    available = true;
                    DimSwap.LOGGER.info("DimSwap: LuckPerms detected — dimswap.command.* / dimswap.alias.* nodes are active "
                            + "(undefined nodes still fall back to op levels)");
                }
            } catch (Throwable t) {
                DimSwap.LOGGER.warn("DimSwap: LuckPerms is present but its API could not be used; using op levels only", t);
            }
        }
        return available;
    }

    @Nullable
    private static Boolean lookup(UUID id, String node) {
        try {
            Object api = providerGet.invoke(null);
            Object user = getUser.invoke(getUserManager.invoke(api), id);
            if (user == null) return null; // not loaded (yet) — let op levels decide
            Object tristate = checkPermission.invoke(getPermissionData.invoke(getCachedData.invoke(user)), node);
            return switch (String.valueOf(tristate)) {
                case "TRUE" -> Boolean.TRUE;
                case "FALSE" -> Boolean.FALSE;
                default -> null;
            };
        } catch (Throwable t) {
            return null; // LuckPerms not ready yet: fall back to op levels
        }
    }

    private static net.minecraft.server.permissions.PermissionCheck opCheck(int level) {
        return switch (Math.max(0, Math.min(4, level))) {
            case 0 -> Commands.LEVEL_ALL;
            case 1 -> Commands.LEVEL_MODERATORS;
            case 2 -> Commands.LEVEL_GAMEMASTERS;
            case 3 -> Commands.LEVEL_ADMINS;
            default -> Commands.LEVEL_OWNERS;
        };
    }
}
