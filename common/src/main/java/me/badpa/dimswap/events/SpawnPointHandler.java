package me.badpa.dimswap.events;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.data.SpawnPointStore;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * Makes personal spawn points group-scoped.
 *
 * Vanilla keeps a single global respawn point per player, so setting a Creative
 * spawn would clobber a Survival bed (and vice-versa). This handler mirrors every
 * spawn-point change into {@link SpawnPointStore} keyed by the DimSwap group of the
 * dimension the spawn is in, so each group keeps its own. {@link RespawnHandler}
 * then picks the correct group's spawn on death.
 *
 * The vanilla set is NOT cancelled — vanilla keeps functioning normally (bed
 * "obstructed" messages, etc.); we only additionally record it per group.
 */
public class SpawnPointHandler {

    public static void onSetSpawn(ServerPlayer player, ResourceKey<Level> spawnLevel, BlockPos pos) {
        String group = Config.groupForDim(spawnLevel);

        if (pos == null) {
            // Spawn is being reset (e.g. bed destroyed) — drop this group's record.
            SpawnPointStore.clear(player, group);
            DimSwap.LOGGER.debug("DimSwap: cleared spawn point for {} in group '{}'",
                    player.getName().getString(), group);
            return;
        }

        SpawnPointStore.set(player, group, new SpawnPointStore.Spawn(
                spawnLevel,
                pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                0f, 0f));
        DimSwap.LOGGER.debug("DimSwap: recorded spawn point for {} in group '{}' at {} {}",
                player.getName().getString(), group, spawnLevel.identifier(), pos);
    }
}
