package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import me.badpa.dimswap.gamerules.GroupClock;
import me.badpa.dimswap.gamerules.LevelDataDimension;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Per-group {@code doDaylightCycle} / {@code doWeatherCycle} (see {@link GroupClock}). */
@Mixin(ServerLevel.class)
public abstract class ServerLevelClockMixin {
    @Shadow @Final private boolean tickTime;
    @Shadow @Final private ServerLevelData serverLevelData;
    @Shadow @Final private MinecraftServer server;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void dimswap$tagLevelData(CallbackInfo ci) {
        if (serverLevelData instanceof LevelDataDimension d) {
            d.dimswap$setDimension(((ServerLevel) (Object) this).dimension());
        }
    }

    /** The overworld's clock reads the global rules; use the overworld group's rules instead. */
    @WrapOperation(method = "tickTime", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/storage/WritableLevelData;getGameRules()Lnet/minecraft/world/level/GameRules;"))
    private GameRules dimswap$levelRules(WritableLevelData data, Operation<GameRules> original) {
        return ((ServerLevel) (Object) this).getGameRules();
    }

    /** Non-overworld levels never tick time; advance an independent group's clock once per tick. */
    @Inject(method = "tickTime", at = @At("HEAD"))
    private void dimswap$tickGroupTime(CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (tickTime) return;
        GroupClock.State s = GroupClock.time(self.dimension());
        if (s != null && s.firstTimeTick(GroupClock.tick())
                && self.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
            self.setDayTime(self.getDayTime() + 1L);
        }
    }

    /** Several levels can share one group's weather; only the first each tick advances its timers. */
    @WrapOperation(method = "advanceWeatherCycle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/GameRules;getBoolean(Lnet/minecraft/world/level/GameRules$Key;)Z"))
    private boolean dimswap$weatherOncePerTick(GameRules rules, GameRules.Key<GameRules.BooleanValue> key,
                                               Operation<Boolean> original) {
        boolean on = original.call(rules, key);
        if (!on) return false;
        GroupClock.State s = GroupClock.weather(((ServerLevel) (Object) this).dimension());
        return s == null || s.firstWeatherTick(GroupClock.tick());
    }

    /**
     * Vanilla sends rain start/stop to every player on the server. Only send it to
     * players whose level shares this level's weather. NeoForge already broadcasts per
     * dimension (a different overload), so there is nothing to wrap there: {@code require = 0}.
     */
    @WrapOperation(method = "advanceWeatherCycle", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;broadcastAll(Lnet/minecraft/network/protocol/Packet;)V"))
    private void dimswap$scopeWeatherBroadcast(PlayerList list, Packet<?> packet, Operation<Void> original) {
        String key = GroupClock.shareKey(((ServerLevel) (Object) this).dimension(), GroupClock.WEATHER_RULE);
        for (ServerPlayer p : list.getPlayers()) {
            if (key.equals(GroupClock.shareKey(p.level().dimension(), GroupClock.WEATHER_RULE))) {
                p.connection.send(packet);
            }
        }
    }
}
