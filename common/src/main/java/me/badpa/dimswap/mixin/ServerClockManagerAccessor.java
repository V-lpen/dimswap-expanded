package me.badpa.dimswap.mixin;

import net.minecraft.world.clock.PackedClockStates;
import net.minecraft.world.clock.ServerClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ServerClockManager.class)
public interface ServerClockManagerAccessor {
    @Invoker("<init>")
    static ServerClockManager dimswap$create(PackedClockStates states) {
        throw new AssertionError();
    }
}
