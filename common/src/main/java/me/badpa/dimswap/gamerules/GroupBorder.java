package me.badpa.dimswap.gamerules;

import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.mixin.DelegateBorderListenerAccessor;
import me.badpa.dimswap.mixin.WorldBorderAccessor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.border.BorderStatus;
import net.minecraft.world.level.border.WorldBorder;

/**
 * Per-group world borders. Vanilla makes every dimension follow the overworld border; here
 * only the overworld group does, every other group has its own. All dimensions of one
 * group share their border, and {@code groupBorders} in the config presets a group border.
 */
public final class GroupBorder {
    private GroupBorder() {}

    /** Make dimensions outside the overworld group stop following the overworld border (and re-attach the rest). */
    public static void syncIndependence(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        WorldBorder ow = overworld.getWorldBorder();
        String owGroup = Config.groupForDim(Level.OVERWORLD);
        for (ServerLevel level : server.getAllLevels()) {
            if (level == overworld) continue;
            WorldBorder border = level.getWorldBorder();
            BorderChangeListener existing = null;
            for (BorderChangeListener l : ((WorldBorderAccessor) ow).dimswap$listeners()) {
                if (l instanceof BorderChangeListener.DelegateBorderChangeListener d
                        && ((DelegateBorderListenerAccessor) d).dimswap$target() == border) {
                    existing = l;
                    break;
                }
            }
            boolean follows = Config.groupForDim(level.dimension()).equals(owGroup);
            if (follows && existing == null) {
                ow.addListener(new BorderChangeListener.DelegateBorderChangeListener(border));
                copy(ow, border);
            } else if (!follows && existing != null) {
                ow.removeListener(existing);
            }
        }
    }

    /** Apply every configured preset to the loaded levels of its group. */
    public static void applyPresets(MinecraftServer server) {
        if (server == null) return;
        syncIndependence(server);
        for (var e : Config.groupBorders().entrySet()) {
            Config.BorderSettings s = e.getValue();
            for (ServerLevel level : server.getAllLevels()) {
                if (!Config.groupForDim(level.dimension()).equals(e.getKey())) continue;
                WorldBorder b = level.getWorldBorder();
                b.setCenter(s.centerX(), s.centerZ());
                b.setSize(s.size());
                b.setDamagePerBlock(s.damagePerBlock());
                b.setWarningBlocks(s.warningBlocks());
            }
        }
    }

    /** Copy the border of {@code source} onto every other loaded level of the same group. */
    public static void mirror(ServerLevel source) {
        MinecraftServer server = source.getServer();
        if (server == null) return;
        String group = Config.groupForDim(source.dimension());
        for (ServerLevel level : server.getAllLevels()) {
            if (level == source || !Config.groupForDim(level.dimension()).equals(group)) continue;
            copy(source.getWorldBorder(), level.getWorldBorder());
        }
    }

    private static void copy(WorldBorder from, WorldBorder to) {
        to.setCenter(from.getCenterX(), from.getCenterZ());
        if (from.getStatus() == BorderStatus.STATIONARY) {
            to.setSize(from.getSize());
        } else {
            to.lerpSizeBetween(from.getSize(), from.getLerpTarget(), from.getLerpRemainingTime());
        }
        to.setDamageSafeZone(from.getDamageSafeZone());
        to.setDamagePerBlock(from.getDamagePerBlock());
        to.setWarningTime(from.getWarningTime());
        to.setWarningBlocks(from.getWarningBlocks());
    }
}
