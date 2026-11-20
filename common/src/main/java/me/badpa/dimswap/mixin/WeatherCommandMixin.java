package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import me.badpa.dimswap.gamerules.GroupClock;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.WeatherCommand;
import net.minecraft.world.level.saveddata.WeatherData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** /weather sets the source level's group weather when that group has its own. */
@Mixin(WeatherCommand.class)
public abstract class WeatherCommandMixin {
    @WrapOperation(method = {"setClear", "setRain", "setThunder"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;setWeatherParameters(IIZZ)V"))
    private static void dimswap$groupWeather(MinecraftServer server, int clear, int rain, boolean raining, boolean thundering,
                                             Operation<Void> original, @Local(argsOnly = true) CommandSourceStack source) {
        WeatherData w = GroupClock.weather(source.getLevel().dimension());
        if (w == null) {
            original.call(server, clear, rain, raining, thundering);
            return;
        }
        w.setClearWeatherTime(clear);
        w.setRainTime(rain);
        w.setThunderTime(rain);
        w.setRaining(raining);
        w.setThundering(thundering);
    }
}
