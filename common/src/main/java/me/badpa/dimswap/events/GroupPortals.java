package me.badpa.dimswap.events;

import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.config.GroupExtras;
import me.badpa.dimswap.data.WorldPoints;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.feature.EndPlatformFeature;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Nether and end portals inside a group that maps its own nether/end copy ({@code groupPortals}).
 * Decided where vanilla picks the destination, so vanilla still finds or builds the exit portal:
 * <ul>
 *   <li>nether portal in the group's overworld → the group's nether copy, coordinates divided by
 *       {@code netherScale} (default 8); in the nether copy → back to the group's overworld, multiplied</li>
 *   <li>end portal in the group's overworld → the group's end copy, onto the obsidian platform;
 *       in the end copy (the exit portal after the dragon) → back to the player's group spawn</li>
 * </ul>
 * Groups without a mapping keep vanilla behaviour (and cross-group portals stay blocked).
 */
public final class GroupPortals {
    private GroupPortals() {}

    /** Vanilla's private exit-portal search, handed in by the mixin. */
    @FunctionalInterface
    public interface ExitPortal {
        @Nullable DimensionTransition find(ServerLevel dest, Entity entity, BlockPos portalPos, BlockPos exitPos,
                                          boolean toNether, WorldBorder border);
    }

    /** Is the nether portal decision ours? Returns null to let vanilla decide. */
    @Nullable
    public static Result nether(ServerLevel level, Entity entity, BlockPos pos, ExitPortal exit) {
        String group = Config.groupForDim(level.dimension());
        ResourceKey<Level> nether = Config.portalDest(group, Config.PortalKind.NETHER);
        if (nether == null) return null;
        boolean inCopy = level.dimension().equals(nether);
        if (!inCopy && level.dimension().equals(Level.NETHER)) return null;
        ResourceKey<Level> destKey = inCopy ? GroupExtras.home(group) : nether;
        if (destKey == null || destKey.equals(level.dimension())) return new Result(null);
        ServerLevel dest = level.getServer().getLevel(destKey);
        if (dest == null) return new Result(null);
        double scale = GroupExtras.netherScale(group);
        double f = inCopy ? scale : 1.0 / scale;
        WorldBorder border = dest.getWorldBorder();
        BlockPos exitPos = border.clampToBounds(entity.getX() * f, entity.getY(), entity.getZ() * f);
        return new Result(exit.find(dest, entity, pos, exitPos, !inCopy, border));
    }

    @Nullable
    public static Result end(ServerLevel level, Entity entity) {
        String group = Config.groupForDim(level.dimension());
        ResourceKey<Level> end = Config.portalDest(group, Config.PortalKind.END);
        if (end == null) return null;
        boolean inCopy = level.dimension().equals(end);
        if (!inCopy && level.dimension().equals(Level.END)) return null;
        var server = level.getServer();
        DimensionTransition.PostDimensionTransition post =
                DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET);

        if (!inCopy) {
            ServerLevel dest = server.getLevel(end);
            if (dest == null) return new Result(null);
            Vec3 v = ServerLevel.END_SPAWN_POINT.getBottomCenter();
            EndPlatformFeature.createEndPlatform(dest, BlockPos.containing(v).below(), true);
            if (entity instanceof ServerPlayer) v = v.subtract(0.0, 1.0, 0.0);
            return new Result(new DimensionTransition(dest, v, entity.getDeltaMovement(),
                    Direction.WEST.toYRot(), entity.getXRot(), post));
        }

        // Leaving the end copy: players go to their spawn in this group, other entities to the group spawn.
        if (entity instanceof ServerPlayer sp) {
            DimensionTransition t = RespawnHandler.resolveGroupSpawn(server, sp, group);
            if (t == null) return new Result(null);
            return new Result(new DimensionTransition(t.newLevel(), t.pos(), Vec3.ZERO, t.yRot(), t.xRot(), post));
        }
        WorldPoints.Point s = Teleports.groupSpawn(server, group);
        ServerLevel dest = s == null ? null : server.getLevel(s.dim());
        if (dest == null || dest == level) return new Result(null);
        return new Result(new DimensionTransition(dest, s.pos(), entity.getDeltaMovement(), entity.getYRot(), entity.getXRot(), post));
    }

    /** A decision: {@code transition} null means "this portal goes nowhere". */
    public record Result(@Nullable DimensionTransition transition) {}
}
