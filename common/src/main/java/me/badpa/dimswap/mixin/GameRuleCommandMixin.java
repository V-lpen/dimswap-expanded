package me.badpa.dimswap.mixin;

import com.mojang.brigadier.context.CommandContext;
import me.badpa.dimswap.gamerules.GroupGameRules;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.GameRuleCommand;
import net.minecraft.world.level.gamerules.GameRule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** {@code /gamerule} reads and writes the rules of the group the command runs in. */
@Mixin(GameRuleCommand.class)
public abstract class GameRuleCommandMixin {
    @Inject(method = "setRule", at = @At("HEAD"), cancellable = true)
    private static <T> void dimswap$setForGroup(
            CommandContext<CommandSourceStack> ctx, GameRule<T> rule, CallbackInfoReturnable<Integer> cir) {
        Integer result = GroupGameRules.commandSet(ctx, rule);
        if (result != null) cir.setReturnValue(result);
    }

    @Inject(method = "queryRule", at = @At("HEAD"), cancellable = true)
    private static <T> void dimswap$queryForGroup(
            CommandSourceStack source, GameRule<T> rule, CallbackInfoReturnable<Integer> cir) {
        Integer result = GroupGameRules.commandQuery(source, rule);
        if (result != null) cir.setReturnValue(result);
    }
}
