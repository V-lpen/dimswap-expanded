package me.badpa.dimswap.events;

import com.mojang.authlib.GameProfile;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.data.PData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;

/**
 * Auto-op zone: players are granted operator status while inside a dimension that
 * belongs to a group listed in {@code opGroups}, and de-opped again when they leave.
 *
 * <p>Two safeguards keep this from stepping on real ops:
 * <ul>
 *   <li>A per-player flag {@code DimSwap/OppedByDimSwap} records that <em>we</em>
 *       granted the op. We only ever de-op a player who carries that flag, so an
 *       operator who was opped by the console keeps their op when passing through a
 *       non-op group.</li>
 *   <li>Names in {@code permanentAdmins} are never de-opped, and are opped on login
 *       regardless of where they are.</li>
 * </ul>
 *
 * Op state is (re)evaluated on login and on every cross-group dimension change.
 */
public class OpZoneHandler {

    private static final String ROOT_KEY = "DimSwap";
    private static final String FLAG_KEY = "OppedByDimSwap";

    public static void onLogin(ServerPlayer player) {
        apply(player, false);
    }

    public static void onChangedDimension(ServerPlayer player) {
        {
            // Delay by one tick: the event fires mid-transition and the client
            // hasn't fully settled into the new dimension yet. Sending the
            // permission-level packet immediately puts it in flight before the
            // client is ready, so mods like Axiom miss the update. One tick later
            // the client is idle and processes it correctly.
            apply(player, true);
        }
    }

    /** Reconcile a player's operator status with the group they are currently in. */
    public static void apply(ServerPlayer player) {
        apply(player, false);
    }

    private static void apply(ServerPlayer player, boolean defer) {
        MinecraftServer server = player.level().getServer();
        if (server == null) return;
        if (!Config.hasOpGroups() && !isPermanentAdmin(player) && !readFlag(player)) return;
        if (defer) {
            server.schedule(new TickTask(server.getTickCount() + 1, () -> {
                if (!player.isRemoved()) reconcile(player, server);
            }));
        } else {
            reconcile(player, server);
        }
    }

    private static void reconcile(ServerPlayer player, MinecraftServer server) {
        PlayerList list = server.getPlayerList();
        GameProfile profile = player.getGameProfile();
        String group = Config.groupForDim(player.level().dimension());

        boolean permAdmin = isPermanentAdmin(player);
        boolean inOpZone = Config.isOpGroup(group);
        boolean isOp = list.isOp(new NameAndId(profile));

        if (permAdmin) {
            // Permanent admins are always op and never carry our flag (never de-opped).
            if (!isOp) {
                list.op(new NameAndId(profile));
                DimSwap.LOGGER.debug("DimSwap: opped permanent admin {}", profile.name());
            }
            writeFlag(player, false);
            return;
        }

        if (inOpZone) {
            if (!isOp) {
                list.op(new NameAndId(profile));
                DimSwap.LOGGER.debug("DimSwap: opped {} entering op group '{}'", profile.name(), group);
            }
            writeFlag(player, true);
        } else {
            // Outside an op zone: only revoke op that WE granted.
            if (readFlag(player) && isOp) {
                list.deop(new NameAndId(profile));
                DimSwap.LOGGER.debug("DimSwap: de-opped {} leaving op zone (now in '{}')", profile.name(), group);
            }
            writeFlag(player, false);
        }
    }

    private static boolean isPermanentAdmin(ServerPlayer player) {
        return Config.isPermanentAdmin(player.getGameProfile().name());
    }

    // ── DimSwap/OppedByDimSwap flag ──────────────────────────────────────────

    private static boolean readFlag(ServerPlayer player) {
        return root(player).getBooleanOr(FLAG_KEY, false);
    }

    private static void writeFlag(ServerPlayer player, boolean value) {
        CompoundTag root = root(player);
        if (value) {
            root.putBoolean(FLAG_KEY, true);
        } else {
            root.remove(FLAG_KEY);
        }
    }

    private static CompoundTag root(ServerPlayer player) {
        CompoundTag data = PData.get(player);
        if (!(data.get(ROOT_KEY) instanceof CompoundTag)) {
            CompoundTag fresh = new CompoundTag();
            data.put(ROOT_KEY, fresh);
            return fresh;
        }
        return data.getCompoundOrEmpty(ROOT_KEY);
    }
}
