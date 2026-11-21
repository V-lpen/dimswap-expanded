package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import me.badpa.dimswap.gamerules.GroupBorder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.WorldBorderCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * /worldborder acts on the border of the level the command runs in (vanilla always uses the
 * overworld border), and after a change the rest of that level group follows.
 */
@Mixin(WorldBorderCommand.class)
public abstract class WorldBorderCommandMixin {
    @WrapOperation(method = {"setDamageBuffer", "setDamageAmount", "setWarningTime", "setWarningDistance",
            "setCenter", "setSize", "getSize"},
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/MinecraftServer;overworld()Lnet/minecraft/server/level/ServerLevel;"))
    private static ServerLevel dimswap$sourceLevel(MinecraftServer server, Operation<ServerLevel> original,
                                                   @Local(argsOnly = true) CommandSourceStack source) {
        return source.getLevel();
    }

    @Inject(method = {"setDamageBuffer", "setDamageAmount", "setWarningTime", "setWarningDistance", "setCenter", "setSize"},
            at = @At("RETURN"))
    private static void dimswap$mirror(CallbackInfoReturnable<Integer> cir,
                                       @Local(argsOnly = true) CommandSourceStack source) {
        GroupBorder.mirror(source.getLevel());
    }
}
