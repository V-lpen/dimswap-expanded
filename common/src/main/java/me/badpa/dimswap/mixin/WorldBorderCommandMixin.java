package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import me.badpa.dimswap.gamerules.GroupBorder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.WorldBorderCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** After /worldborder changes the border of the level it ran in, the rest of that level's group follows. */
@Mixin(WorldBorderCommand.class)
public abstract class WorldBorderCommandMixin {
    @Inject(method = {"setDamageBuffer", "setDamageAmount", "setWarningTime", "setWarningDistance", "setCenter", "setSize"},
            at = @At("RETURN"))
    private static void dimswap$mirror(CallbackInfoReturnable<Integer> cir,
                                       @Local(argsOnly = true) CommandSourceStack source) {
        GroupBorder.mirror(source.getLevel());
    }
}
