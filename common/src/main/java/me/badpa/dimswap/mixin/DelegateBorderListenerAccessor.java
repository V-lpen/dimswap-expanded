package me.badpa.dimswap.mixin;

import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The border a delegate listener forwards the overworld border changes to. */
@Mixin(BorderChangeListener.DelegateBorderChangeListener.class)
public interface DelegateBorderListenerAccessor {
    @Accessor("worldBorder")
    WorldBorder dimswap$target();
}
