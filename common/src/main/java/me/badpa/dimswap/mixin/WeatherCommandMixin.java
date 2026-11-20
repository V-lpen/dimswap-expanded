package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import me.badpa.dimswap.gamerules.GroupClock;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.WeatherCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** /weather sets the source level's group weather when that group has its own. */
@Mixin(WeatherCommand.class)
public abstract class WeatherCommandMixin {
    @WrapOperation(method = {"setClear", "setRain", "setThunder"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;overworld()Lnet/minecraft/server/level/ServerLevel;"))
    private static ServerLevel dimswap$groupLevel(MinecraftServer server, Operation<ServerLevel> original,
                                                  @Local(argsOnly = true) CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        return GroupClock.weather(level.dimension()) != null ? level : original.call(server);
    }
}
