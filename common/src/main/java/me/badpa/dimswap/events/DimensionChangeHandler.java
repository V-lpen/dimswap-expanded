package me.badpa.dimswap.events;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.commands.DimSwapCommands;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.data.PlayerState;
import me.badpa.dimswap.data.ReturnContext;
import me.badpa.dimswap.data.StateStore;
import me.badpa.dimswap.events.TabListHandler;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import me.badpa.dimswap.mixin.EntityAccessor;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Save state of FROM-dim before the travel, restore TO-dim state after arrival.
 *
 * Save phase runs from the head of ServerPlayer#changeDimension (pre-travel) so we capture
 * what the player actually had while still in the old dimension.
 * Restore phase runs from Fabric's AFTER_PLAYER_CHANGE_WORLD (post-travel)
 * so we modify them on the new server-side context.
 */
public class DimensionChangeHandler {

    // Players with a group-swap redirect already scheduled for next tick, so a portal
    // the player is still standing in doesn't queue the swap over and over.
    private static final Set<UUID> pendingRedirect = ConcurrentHashMap.newKeySet();

    /** @return false to cancel the travel. */
    public static boolean onTravel(ServerPlayer player, ResourceKey<Level> to) {
        ResourceKey<Level> from = player.level().dimension();
        String fromGroup = Config.groupForDim(from);
        String toGroup = Config.groupForDim(to);
        if (fromGroup.equals(toGroup)) return true;

        // Only a NETHER/END PORTAL is intercepted — a portal is in progress iff the
        // entity carries an active PortalProcessor at travel time (NeoForge exposes it
        // as a public field). Command teleports (/tp, aliases, our own managed moves)
        // have none, so they fall through to the normal cross-group state swap below.
        //
        // A cross-group portal would otherwise dump the player in the destination
        // group's literal dimension (e.g. a creative-world nether portal → SURVIVAL's
        // nether). Groups are isolated worlds, so we always cancel that raw travel. If
        // the player's current group configures a same-group nether/end (groupPortals),
        // we redirect them there instead; otherwise the portal simply does nothing.
        boolean viaPortal = ((EntityAccessor) player).dimswap$getPortalProcess() != null;
        if (viaPortal && !Teleports.isManaged(player)) {
            Config.PortalKind kind = to.equals(Level.NETHER) ? Config.PortalKind.NETHER
                    : to.equals(Level.END) ? Config.PortalKind.END : null;
            ResourceKey<Level> dest = kind == null ? null : Config.portalDest(fromGroup, kind);
            if (dest == null) {
                DimSwap.LOGGER.debug("DimSwap: blocked cross-group portal for {} — group '{}' has no {} destination",
                        player.getName().getString(), fromGroup, kind);
                return false;
            }

            if (pendingRedirect.add(player.getUUID())) {
                var srv = player.level().getServer();
                srv.schedule(new TickTask(srv.getTickCount() + 1, () -> {
                    pendingRedirect.remove(player.getUUID());
                    if (player.hasDisconnected()) return;
                    try {
                        DimSwapCommands.portalRedirect(player, dest);
                    } catch (Throwable t) {
                        DimSwap.LOGGER.error("DimSwap: portal redirect for {} failed",
                                player.getName().getString(), t);
                    }
                }));
            }
            return false;
        }

        // Group access rules (groupAccess): permission, whitelist, player limit.
        if (!Teleports.isForced(player)) {
            String why = Teleports.denyReason(player, toGroup);
            if (why != null) {
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal(why)
                        .withStyle(net.minecraft.ChatFormatting.RED));
                return false;
            }
        }

        // Anyone editing this player's inventories (DimSwap or InvView) must finish first,
        // or their edits would land in the wrong group.
        me.badpa.dimswap.inv.InvEditor.closeViewersOf(player);

        try {
            // Hand the cursor stack and crafting-grid items back to the inventory first, so
            // they are saved with this group instead of riding along into the next one.
            player.closeContainer();
            PlayerState snap = PlayerState.capture(player, fromGroup);
            StateStore.save(player, fromGroup, snap);
            DimSwap.LOGGER.debug("DimSwap: saved state for {} in group '{}'",
                    player.getName().getString(), fromGroup);
        } catch (Throwable t) {
            DimSwap.LOGGER.error("DimSwap: failed to save state for {} in group '{}'",
                    player.getName().getString(), fromGroup, t);
        }

        // Record where the player came from, so a later return can bring them back
        // to the exact source dimension/position. This is fully automatic — every
        // cross-group move is potentially reversible. Skip it only when this move is
        // itself a return into the group the current context points at: that
        // transition CONSUMES the context (see onChanged), so it must not overwrite
        // it. Captured pre-travel, while the player is still in the source dim, so
        // the position is exact.
        try {
            ReturnContext rc = ReturnContext.read(player);
            boolean returning = rc != null && rc.sourceGroup.equals(toGroup);
            if (!returning) {
                ReturnContext.write(player, ReturnContext.fromCurrent(player, fromGroup));
                DimSwap.LOGGER.debug("DimSwap: recorded ReturnContext for {} → source group '{}' dim {}",
                        player.getName().getString(), fromGroup, from.identifier());
            }
        } catch (Throwable t) {
            DimSwap.LOGGER.error("DimSwap: failed to record ReturnContext for {}",
                    player.getName().getString(), t);
        }
        return true;
    }

    public static void onChanged(ServerPlayer player, ResourceKey<Level> fromDim, ResourceKey<Level> toDim) {
        String fromGroup = Config.groupForDim(fromDim);
        String toGroup = Config.groupForDim(toDim);
        if (fromGroup.equals(toGroup)) return;

        // A "return" is any cross-group move back into the group the player's
        // ReturnContext points at. On a return, whoever triggered it (a return alias
        // or an explicit /tp) has already chosen the arrival position, so the
        // destination snapshot's own saved position must not override it — and we
        // consume the context afterward.
        ReturnContext rc = ReturnContext.read(player);
        boolean returning = rc != null && rc.sourceGroup.equals(toGroup);

        boolean restored = enter(player, toGroup, !returning);

        // Consume the ReturnContext only after a successful return (spec §7 step 8,
        // §30). Death never reaches here, so it can't consume it.
        if (returning && restored) {
            ReturnContext.clear(player);
            DimSwap.LOGGER.debug("DimSwap: consumed ReturnContext for {} returning to group '{}'",
                    player.getName().getString(), toGroup);
        }

        // Refresh tab-list. Broadcast immediately and again 2 ticks later — the
        // packet writer calls getTabListDisplayName which fires TabListNameFormat
        // (handled in TabListHandler), so each broadcast picks up the player's
        // CURRENT group from the freshly-resolved level().dimension().
        refreshTabList(player);
        // per-group permissions (LuckPerms context dimswap:group): recompute, then resend the command tree
        me.badpa.dimswap.perm.GroupContext.changed(player);
        player.level().getServer().getCommands().sendCommands(player);
        var entering = DisplayNames.of(toGroup);
        if (entering != null) {
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(
                    net.minecraft.network.chat.Component.literal("Entering ").withStyle(net.minecraft.ChatFormatting.GRAY).append(entering)));
        }
        var server = player.level().getServer();
        server.schedule(new net.minecraft.server.TickTask(server.getTickCount() + 2,
                () -> refreshTabList(player)));
    }

    /**
     * Load {@code toGroup}'s saved state onto the player (or wipe it on a first visit), apply
     * the group's default gamemode and remember that the live state now belongs to that group.
     *
     * @return true if the state was restored without an error
     */
    private static boolean enter(ServerPlayer player, String toGroup, boolean restorePosition) {
        boolean restored = false;
        boolean firstVisit = false;
        try {
            PlayerState saved = StateStore.load(player, toGroup);
            firstVisit = saved == null;
            if (saved != null) {
                saved.apply(player, toGroup, restorePosition);
                DimSwap.LOGGER.debug("DimSwap: restored state for {} in group '{}'",
                        player.getName().getString(), toGroup);
            } else {
                PlayerState.wipe(player, toGroup);
                DimSwap.LOGGER.debug("DimSwap: first visit — wiped state for {} entering group '{}'",
                        player.getName().getString(), toGroup);
            }
            restored = true;
        } catch (Throwable t) {
            DimSwap.LOGGER.error("DimSwap: failed to restore state for {} in group '{}' — wiping defensively",
                    player.getName().getString(), toGroup, t);
            try { PlayerState.wipe(player, toGroup); } catch (Throwable ignored) {}
        }
        StateStore.setActive(player, toGroup);

        // Group default gamemode: on a first visit, or always if the group doesn't save gamemode.
        String defMode = Config.groupGameMode(toGroup);
        if (defMode != null && (firstVisit || !Config.saveForGroup(toGroup).gamemode)) {
            var gm = net.minecraft.world.level.GameType.byName(defMode, null);
            if (gm != null) player.setGameMode(gm);
            else DimSwap.LOGGER.warn("DimSwap: unknown gamemode '{}' for group '{}'", defMode, toGroup);
        }
        return restored;
    }

    /**
     * Make sure the player's live state belongs to the group of the dimension they are in.
     * They can disagree when a player logs in somewhere vanilla moved them (their dimension was
     * deleted or unloaded), or when the config moved the dimension they stand in to another
     * group. Without this their old group's inventory would leak into the new one.
     */
    public static void reconcile(ServerPlayer player) {
        String group = Config.groupForDim(player.level().dimension());
        String active = StateStore.getActive(player);
        if (active == null) {
            StateStore.setActive(player, group);
            return;
        }
        if (active.equals(group)) return;
        DimSwap.LOGGER.warn("DimSwap: {} carries state from group '{}' but is in group '{}' — swapping",
                player.getName().getString(), active, group);
        try {
            player.closeContainer();
            // The old position is meaningless: the player was moved without us seeing it.
            net.minecraft.nbt.CompoundTag snap = PlayerState.capture(player, active).toNbt();
            snap.remove("Pos");
            StateStore.save(player, active, PlayerState.fromNbt(snap));
        } catch (Throwable t) {
            DimSwap.LOGGER.error("DimSwap: failed to save state for {} in group '{}'",
                    player.getName().getString(), active, t);
        }
        enter(player, group, false);
        refreshTabList(player);
    }

    private static void refreshTabList(ServerPlayer player) {
        try {
            var packet = new ClientboundPlayerInfoUpdatePacket(
                    EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME),
                    List.of(player));
            player.level().getServer().getPlayerList().broadcastAll(packet);
        } catch (Throwable t) {
            DimSwap.LOGGER.debug("DimSwap: tab-list refresh failed (non-fatal)", t);
        }
    }
}
