package me.badpa.dimswap.mixin;

import me.badpa.dimswap.config.Config;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Per-group difficulty. {@code getDifficulty()} is a default method on LevelAccessor
 * that Level/ServerLevel don't override, so we add the override here; every caller
 * (mob spawning, damage scaling, hunger, regional difficulty) dispatches to it.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelDifficultyMixin {
    public Difficulty getDifficulty() {
        Level self = (Level) (Object) this;
        if (Config.hasGroupDifficulties()) {
            Difficulty d = Config.groupDifficulty(Config.groupForDim(self.dimension()));
            if (d != null) return d;
        }
        return self.getLevelData().getDifficulty();
    }
}
