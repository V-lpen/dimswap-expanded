package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import me.badpa.dimswap.gamerules.GroupClock;
import me.badpa.dimswap.gamerules.GroupClockOwner;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A group's clock manager reads its group's {@code advance_time} (while ticking and
 * while building its sync packet), and its clock changes are only sent to players
 * in that group. Changes to the server's own clocks skip players in such groups.
 */
@Mixin(ServerClockManager.class)
public abstract class ServerClockManagerMixin implements GroupClockOwner {
    @Unique private String dimswap$group;
    @Unique private GameRules dimswap$prevRules;

    @Override
    public void dimswap$setGroup(String group) {
        this.dimswap$group = group;
    }

    @Override
    public String dimswap$getGroup() {
        return dimswap$group;
    }

    @Unique
    private void dimswap$enter() {
        dimswap$prevRules = GroupClock.CURRENT_RULES.get();
        if (dimswap$group != null) GroupClock.CURRENT_RULES.set(GroupClock.rulesOf(dimswap$group));
    }

    @Unique
    private void dimswap$exit() {
        GroupClock.CURRENT_RULES.set(dimswap$prevRules);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void dimswap$tickHead(CallbackInfo ci) { dimswap$enter(); }

    @Inject(method = "tick", at = @At("RETURN"))
    private void dimswap$tickReturn(CallbackInfo ci) { dimswap$exit(); }

    @Inject(method = "createFullSyncPacket", at = @At("HEAD"))
    private void dimswap$syncHead(CallbackInfoReturnable<?> cir) { dimswap$enter(); }

    @Inject(method = "createFullSyncPacket", at = @At("RETURN"))
    private void dimswap$syncReturn(CallbackInfoReturnable<?> cir) { dimswap$exit(); }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;getGlobalGameRules()Lnet/minecraft/world/level/gamerules/GameRules;"))
    private GameRules dimswap$groupRules(MinecraftServer server, Operation<GameRules> original) {
        GameRules r = GroupClock.CURRENT_RULES.get();
        return r != null ? r : original.call(server);
    }

    @WrapOperation(method = "modifyClock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;broadcastAll(Lnet/minecraft/network/protocol/Packet;)V"))
    private void dimswap$scopeClockSync(PlayerList list, Packet<?> packet, Operation<Void> original) {
        GroupClock.sendTo(dimswap$group == null ? "" : dimswap$group, GroupClock.TIME_RULE, packet);
    }
}
