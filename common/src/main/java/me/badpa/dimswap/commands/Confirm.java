package me.badpa.dimswap.commands;

import com.mojang.brigadier.context.CommandContext;
import me.badpa.dimswap.config.GroupExtras;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToIntFunction;

/**
 * {@code /dimswap confirm}: destructive commands (world delete, clone, import, reset) only run once
 * the same sender confirms within 30 seconds. Off with {@code "requireConfirm": false}.
 */
public final class Confirm {
    private Confirm() {}

    private static final long TIMEOUT_MS = 30_000;

    private record Pending(String what, CommandContext<CommandSourceStack> ctx, ToIntFunction<CommandContext<CommandSourceStack>> action, long expires) {}

    private static final Map<String, Pending> pending = new ConcurrentHashMap<>();

    private static String key(CommandSourceStack src) {
        return src.getPlayer() != null ? src.getPlayer().getStringUUID() : "#" + src.getTextName();
    }

    /** Run {@code action} now if confirmation is off, else park it until {@code /dimswap confirm}. */
    public static int require(CommandContext<CommandSourceStack> ctx, String what,
                              ToIntFunction<CommandContext<CommandSourceStack>> action) {
        if (!GroupExtras.requireConfirm()) return action.applyAsInt(ctx);
        long now = System.currentTimeMillis();
        pending.values().removeIf(x -> x.expires() < now);
        pending.put(key(ctx.getSource()), new Pending(what, ctx, action, System.currentTimeMillis() + TIMEOUT_MS));
        ctx.getSource().sendSuccess(() -> Component.literal("This will " + what + ". ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal("[Confirm]").withStyle(s -> s.withColor(ChatFormatting.RED).withBold(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/dimswap confirm"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("/dimswap confirm")))))
                .append(Component.literal(" or run /dimswap confirm within 30 seconds.").withStyle(ChatFormatting.YELLOW)), false);
        return 1;
    }

    public static int confirm(CommandContext<CommandSourceStack> ctx) {
        Pending p = pending.remove(key(ctx.getSource()));
        if (p == null || p.expires() < System.currentTimeMillis()) {
            ctx.getSource().sendFailure(Component.literal("Nothing to confirm (or it expired)."));
            return 0;
        }
        return p.action().applyAsInt(p.ctx());
    }

    public static int cancel(CommandContext<CommandSourceStack> ctx) {
        Pending p = pending.remove(key(ctx.getSource()));
        ctx.getSource().sendSuccess(() -> Component.literal(p == null ? "Nothing to cancel." : "Cancelled: " + p.what() + "."), false);
        return p == null ? 0 : 1;
    }
}
