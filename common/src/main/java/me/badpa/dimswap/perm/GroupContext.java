package me.badpa.dimswap.perm;

import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.server.level.ServerPlayer;

/**
 * LuckPerms context {@code dimswap:group=<group>}: the group of the dimension the player is in.
 * Any permission (DimSwap's or another mod's) can then be granted or denied per group:
 * <pre>/lp group default permission set some.node false dimswap:group=creative</pre>
 * Only touches LuckPerms classes when LuckPerms is loaded.
 */
public final class GroupContext {
    private GroupContext() {}

    public static final String KEY = "dimswap:group";
    private static boolean registered;

    /** Register the calculator once LuckPerms' API is up (server started). */
    public static void register() {
        if (registered || !Platform.get().isModLoaded("luckperms")) return;
        try {
            Impl.register();
            registered = true;
            DimSwap.LOGGER.info("DimSwap: LuckPerms context '{}' registered", KEY);
        } catch (Throwable t) {
            DimSwap.LOGGER.warn("DimSwap: could not register the LuckPerms context '{}'", KEY, t);
        }
    }

    /** Tell LuckPerms the player's contexts changed (after a group change). */
    public static void changed(ServerPlayer p) {
        if (!registered) return;
        try {
            Impl.signal(p);
        } catch (Throwable t) {
            DimSwap.LOGGER.debug("DimSwap: LuckPerms context update failed", t);
        }
    }

    /** Separate class so LuckPerms types are only loaded when LuckPerms is present. */
    private static final class Impl implements net.luckperms.api.context.ContextCalculator<ServerPlayer> {
        static void register() {
            net.luckperms.api.LuckPermsProvider.get().getContextManager().registerCalculator(new Impl());
        }

        static void signal(ServerPlayer p) {
            net.luckperms.api.LuckPermsProvider.get().getContextManager().signalContextUpdate(p);
        }

        @Override
        public void calculate(ServerPlayer target, net.luckperms.api.context.ContextConsumer consumer) {
            consumer.accept(KEY, Config.groupForDim(target.level().dimension()));
        }

        @Override
        public net.luckperms.api.context.ContextSet estimatePotentialContexts() {
            var b = net.luckperms.api.context.ImmutableContextSet.builder();
            for (String g : Config.groups().keySet()) b.add(KEY, g);
            b.add(KEY, "default");
            return b.build();
        }
    }
}
