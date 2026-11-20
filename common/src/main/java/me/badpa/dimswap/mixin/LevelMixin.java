package me.badpa.dimswap.mixin;

import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.gamerules.GroupGameRules;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Layer per-group gamerule overrides over the global rules (26.x: rules live on ServerLevel). */
@Mixin(ServerLevel.class)
public abstract class LevelMixin {
    @Inject(method = "getGameRules", at = @At("HEAD"), cancellable = true)
    private void dimswap$groupRules(CallbackInfoReturnable<GameRules> cir) {
        if (!Config.groupGameRulesEnabled()) return;
        ServerLevel self = (ServerLevel) (Object) this;
        GameRules global = self.getServer().getGameRules();
        GameRules rules = GroupGameRules.forGroup(Config.groupForDim(self.dimension()), global);
        if (rules != global) cir.setReturnValue(rules);
    }
}
