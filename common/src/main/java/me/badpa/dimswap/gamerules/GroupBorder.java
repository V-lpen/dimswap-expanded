package me.badpa.dimswap.gamerules;

import me.badpa.dimswap.config.Config;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.border.BorderStatus;
import net.minecraft.world.level.border.WorldBorder;

/**
 * Per-group world borders. 26.x gives every dimension its own border already; this makes
 * all dimensions of one group share theirs (so a group's nether matches its overworld) and
 * lets {@code groupBorders} in the config preset a group's border.
 */
public final class GroupBorder {
    private GroupBorder() {}

    /** Apply every configured preset to the loaded levels of its group. */
    public static void applyPresets(MinecraftServer server) {
        if (server == null) return;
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

    /** Copy {@code source}'s border onto every other loaded level of the same group. */
    public static void mirror(ServerLevel source) {
        MinecraftServer server = source.getServer();
        if (server == null) return;
        String group = Config.groupForDim(source.dimension());
        WorldBorder from = source.getWorldBorder();
        for (ServerLevel level : server.getAllLevels()) {
            if (level == source || !Config.groupForDim(level.dimension()).equals(group)) continue;
            WorldBorder to = level.getWorldBorder();
            to.setCenter(from.getCenterX(), from.getCenterZ());
            if (from.getStatus() == BorderStatus.STATIONARY) {
                to.setSize(from.getSize());
            } else {
                to.lerpSizeBetween(from.getSize(), from.getLerpTarget(), from.getLerpTime(), level.getGameTime());
            }
            to.setSafeZone(from.getSafeZone());
            to.setDamagePerBlock(from.getDamagePerBlock());
            to.setWarningTime(from.getWarningTime());
            to.setWarningBlocks(from.getWarningBlocks());
        }
    }
}
