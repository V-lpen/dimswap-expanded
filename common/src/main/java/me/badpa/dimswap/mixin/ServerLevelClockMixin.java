package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import me.badpa.dimswap.gamerules.GroupClock;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.saveddata.WeatherData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Per-group {@code advance_time} / {@code advance_weather} (see {@link GroupClock}). */
@Mixin(ServerLevel.class)
public abstract class ServerLevelClockMixin {
    @Inject(method = "clockManager", at = @At("HEAD"), cancellable = true)
    private void dimswap$groupClocks(CallbackInfoReturnable<ServerClockManager> cir) {
        ServerClockManager m = GroupClock.clocks(((ServerLevel) (Object) this).dimension());
        if (m != null) cir.setReturnValue(m);
    }

    @Inject(method = "getWeatherData", at = @At("HEAD"), cancellable = true)
    private void dimswap$groupWeather(CallbackInfoReturnable<WeatherData> cir) {
        WeatherData w = GroupClock.weather(((ServerLevel) (Object) this).dimension());
        if (w != null) cir.setReturnValue(w);
    }

    /** Sleeping skips the night on this level's clocks, not always the server's. */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;clockManager()Lnet/minecraft/world/clock/ServerClockManager;"))
    private ServerClockManager dimswap$sleepClocks(MinecraftServer server, Operation<ServerClockManager> original) {
        return ((ServerLevel) (Object) this).clockManager();
    }

    /** Initial rain/thunder level comes from this level's weather. */
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;getWeatherData()Lnet/minecraft/world/level/saveddata/WeatherData;"))
    private WeatherData dimswap$initWeather(MinecraftServer server, Operation<WeatherData> original) {
        return ((ServerLevel) (Object) this).getWeatherData();
    }

    /** Several levels can share one group's weather; only the first each tick advances its timers. */
    @WrapOperation(method = "advanceWeatherCycle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/gamerules/GameRules;get(Lnet/minecraft/world/level/gamerules/GameRule;)Ljava/lang/Object;"))
    private Object dimswap$weatherOncePerTick(GameRules rules, GameRule<?> rule, Operation<Object> original) {
        Object v = original.call(rules, rule);
        if (!Boolean.TRUE.equals(v)) return v;
        ServerLevel self = (ServerLevel) (Object) this;
        if (GroupClock.weather(self.dimension()) == null) return v;
        return GroupClock.firstWeatherTick(self.dimension()) ? v : Boolean.FALSE;
    }

    /**
     * Vanilla sends rain start/stop to every player; only send it to players sharing this weather.
     * NeoForge already broadcasts per dimension (a different overload): {@code require = 0}.
     */
    @WrapOperation(method = "advanceWeatherCycle", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;broadcastAll(Lnet/minecraft/network/protocol/Packet;)V"))
    private void dimswap$scopeWeatherBroadcast(PlayerList list, Packet<?> packet, Operation<Void> original) {
        ServerLevel self = (ServerLevel) (Object) this;
        GroupClock.sendTo(GroupClock.shareKey(self.dimension(), GroupClock.WEATHER_RULE), GroupClock.WEATHER_RULE, packet);
    }
}
