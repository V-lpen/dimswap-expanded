package me.badpa.dimswap.events;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.data.SpawnPointStore;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import me.badpa.dimswap.data.PData;

/**
 * Enforces the core death rule: <b>the group a player dies in determines the group
 * they respawn in.</b> A vanilla spawn point belonging to another DimSwap group must
 * never drag the player across a group boundary.
 *
 * Two hooks:
 * <ul>
 *   <li>{@link PlayerEvent.Clone} - Minecraft builds a brand-new ServerPlayer on
 *       respawn and only copies the vanilla {@code PlayerPersisted} sub-tag. Our
 *       whole {@code DimSwap} compound (group snapshots, ReturnContext, SpawnPoints)
 *       lives at the top level, so we copy it across explicitly or it is lost.</li>
 *   <li>{@link PlayerRespawnPositionEvent} - fired with the still-in-death-dimension
 *       old player before the new one is created. If the planned respawn would land
 *       in a different group, we redirect it to the death group's own spawn.</li>
 * </ul>
 */
public class RespawnHandler {

    private static final String ROOT_KEY = "DimSwap";

    /** Preserve all DimSwap persistent data across the death/respawn (and end-return) clone. */
    public static void onClone(ServerPlayer original, ServerPlayer clone, boolean wasDeath) {
        CompoundTag oldData = PData.get(original);
        if ((oldData.get(ROOT_KEY) instanceof CompoundTag)) {
            PData.get(clone).put(ROOT_KEY, oldData.getCompoundOrEmpty(ROOT_KEY).copy());
            DimSwap.LOGGER.debug("DimSwap: carried DimSwap data across clone for {} (wasDeath={})",
                    clone.getName().getString(), wasDeath);
        }
    }

    /** Force the respawn to stay inside the group the player died in. */
    /** @return the transition to use (the planned one when nothing changes). */
    public static TeleportTransition onRespawnPosition(ServerPlayer dead, TeleportTransition planned) {
        MinecraftServer server = dead.level().getServer();
        if (server == null || planned == null) return planned;

        ResourceKey<Level> deathDim = dead.level().dimension();
        String deathGroup = Config.groupForDim(deathDim);

        String plannedGroup = Config.groupForDim(planned.newLevel().dimension());

        // Same group already - nothing to enforce (spec §20: no unnecessary change).
        if (plannedGroup.equals(deathGroup)) return planned;

        TeleportTransition override = resolveGroupSpawn(server, dead, deathGroup);
        if (override == null) {
            DimSwap.LOGGER.warn("DimSwap: could not resolve a respawn for {} in death group '{}' " +
                            "(planned group '{}') - leaving vanilla respawn in place",
                    dead.getName().getString(), deathGroup, plannedGroup);
            return planned;
        }

        DimSwap.LOGGER.debug("DimSwap: redirected respawn of {} from group '{}' to death group '{}' at {}",
                dead.getName().getString(), plannedGroup, deathGroup,
                override.newLevel().dimension().identifier());
        return override;
    }

    /**
     * Resolve where a player should respawn within {@code group}: their group-scoped
     * personal spawn if one is set and still valid, otherwise the shared world spawn
     * of the group's first dimension.
     */
    public static TeleportTransition resolveGroupSpawn(MinecraftServer server, ServerPlayer player, String group) {
        SpawnPointStore.Spawn s = SpawnPointStore.get(player, group);
        if (s != null && Config.groupForDim(s.dimension()).equals(group)) {
            ServerLevel lvl = server.getLevel(s.dimension());
            if (lvl != null) {
                return new TeleportTransition(lvl,
                        new Vec3(s.x(), s.y(), s.z()), Vec3.ZERO, s.yaw(), s.pitch(),
                        TeleportTransition.DO_NOTHING);
            }
        }

        // The group's spawn: its home dimension's /dimswap setspawn point, else its world spawn.
        me.badpa.dimswap.data.WorldPoints.Point sp = Teleports.groupSpawn(server, group);
        if (sp == null) return null;
        ServerLevel lvl = server.getLevel(sp.dim());
        if (lvl == null) return null;
        return new TeleportTransition(lvl, sp.pos(), Vec3.ZERO, sp.yaw(), sp.pitch(),
                TeleportTransition.DO_NOTHING);
    }
}
