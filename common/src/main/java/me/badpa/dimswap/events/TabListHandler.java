package me.badpa.dimswap.events;

import me.badpa.dimswap.config.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Renders the "[group-label]" suffix on tab-list entries.
 *
 * Uses two paths to be robust:
 *  - {@code TabListNameFormat} event for vanilla's automatic queries
 *  - {@code PlayerLoggedInEvent} sets the player's tab display name explicitly
 *    so the first-render is correct
 *
 * DimensionChangeHandler also calls {@link #computeTabName} directly + broadcasts
 * an update packet after a dim swap to beat the race with vanilla's ADD_PLAYER.
 */
public class TabListHandler {

    @Nullable
    public static Component computeTabName(ServerPlayer player) {
        String group = Config.groupForDim(player.level().dimension());
        net.minecraft.network.chat.MutableComponent display = DisplayNames.of(group);
        if (display != null) {
            return Component.empty().append(player.getName()).append(Component.literal(" [").withStyle(ChatFormatting.GRAY))
                    .append(display).append(Component.literal("]").withStyle(ChatFormatting.GRAY));
        }
        String label = Config.tabLabel(group);
        if (label == null || label.isEmpty()) {
            if ("default".equals(group)) return null; // vanilla rendering, no suffix
            label = group;
        }
        return Component.empty()
                .append(player.getName())
                .append(Component.literal(" [" + label + "]").withStyle(ChatFormatting.GRAY));
    }

    /** Chat prefix ("[Creative] ") for a player's display name, or null for none. */
    @Nullable
    public static Component chatPrefix(ServerPlayer player) {
        if (!me.badpa.dimswap.config.GroupExtras.chatPrefix()) return null;
        net.minecraft.network.chat.MutableComponent display = DisplayNames.of(Config.groupForDim(player.level().dimension()));
        if (display == null) return null;
        return Component.literal("[").withStyle(ChatFormatting.GRAY).append(display)
                .append(Component.literal("] ").withStyle(ChatFormatting.GRAY));
    }

    // Note: ServerPlayer in 1.21.1 doesn't expose a public setTabListDisplayName.
    // The TabListNameFormat event above is the only path to override the name.
    // DimensionChangeHandler broadcasts UPDATE_DISPLAY_NAME after a dim swap so
    // clients re-query and pick up the new label.
}
