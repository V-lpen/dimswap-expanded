package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import me.badpa.dimswap.gamerules.GroupClock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The "paused" flag sent to clients follows the current group's {@code advance_time}. */
@Mixin(ServerClockManager.ServerClockInstance.class)
public abstract class ServerClockInstanceMixin {
    @WrapOperation(method = "packNetworkState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;getGlobalGameRules()Lnet/minecraft/world/level/gamerules/GameRules;"))
    private GameRules dimswap$groupRules(MinecraftServer server, Operation<GameRules> original) {
        GameRules r = GroupClock.CURRENT_RULES.get();
        return r != null ? r : original.call(server);
    }
}
