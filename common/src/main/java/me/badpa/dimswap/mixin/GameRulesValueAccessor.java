package me.badpa.dimswap.mixin;

import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GameRules.Value.class)
public interface GameRulesValueAccessor {
    @Accessor("type")
    GameRules.Type<?> dimswap$getType();

    @Invoker("deserialize")
    void dimswap$deserialize(String value);
}
