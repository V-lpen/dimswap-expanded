package me.badpa.dimswap.mixin;

import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.gamerules.GroupGameRules;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Layer per-group gamerule overrides over the global rules for server levels. */
@Mixin(Level.class)
public abstract class LevelMixin {
    @Shadow @Final public boolean isClientSide;
    @Shadow @Final protected WritableLevelData levelData;

    @Inject(method = "getGameRules", at = @At("HEAD"), cancellable = true)
    private void dimswap$groupRules(CallbackInfoReturnable<GameRules> cir) {
        if (isClientSide || !Config.groupGameRulesEnabled()) return;
        GameRules global = levelData.getGameRules();
        GameRules rules = GroupGameRules.forGroup(Config.groupForDim(((Level) (Object) this).dimension()), global);
        if (rules != global) cir.setReturnValue(rules);
    }
}
