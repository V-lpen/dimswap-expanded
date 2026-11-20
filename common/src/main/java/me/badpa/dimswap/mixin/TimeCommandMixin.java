package me.badpa.dimswap.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import me.badpa.dimswap.gamerules.GroupClock;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.TimeCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

/** /time set|add only changes levels that share the source level's clock. */
@Mixin(TimeCommand.class)
public abstract class TimeCommandMixin {
    @WrapOperation(method = {"setTime", "addTime"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;getAllLevels()Ljava/lang/Iterable;"))
    private static Iterable<ServerLevel> dimswap$sameClock(MinecraftServer server, Operation<Iterable<ServerLevel>> original,
                                                          @Local(argsOnly = true) CommandSourceStack source) {
        String key = GroupClock.shareKey(source.getLevel().dimension(), GroupClock.TIME_RULE);
        List<ServerLevel> out = new ArrayList<>();
        for (ServerLevel l : original.call(server)) {
            if (key.equals(GroupClock.shareKey(l.dimension(), GroupClock.TIME_RULE))) out.add(l);
        }
        return out;
    }
}
