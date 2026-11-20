package me.badpa.dimswap.gamerules;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Lets a {@code DerivedLevelData} know which level it belongs to (set when the level is built). */
public interface LevelDataDimension {
    void dimswap$setDimension(ResourceKey<Level> dim);
}
