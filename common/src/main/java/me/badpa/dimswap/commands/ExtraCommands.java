package me.badpa.dimswap.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.gamerules.GroupGameRules;
import me.badpa.dimswap.perm.Perms;
import me.badpa.dimswap.worlds.DimSwapWorlds;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.world.level.gamerules.GameRule;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/**
 * Fabric-port additions:
 * <ul>
 *   <li>{@code /dimswap world create <name> <group> [flat|normal] [gamemode]}, {@code delete <name>}, {@code list}</li>
 *   <li>{@code /dimswap gamerule <group> [<rule> [<value>|reset]]}</li>
 *   <li>{@code /dimswap difficulty <group> [<difficulty>|reset]}</li>
 *   <li>{@code /dimswap editor [stop]} — embedded web config editor</li>
 * </ul>
 */
public final class ExtraCommands {
    private ExtraCommands() {}

    private static final SuggestionProvider<CommandSourceStack> GROUPS = (ctx, b) ->
            SharedSuggestionProvider.suggest(Config.groups().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> CREATED = (ctx, b) ->
            SharedSuggestionProvider.suggest(DimSwapWorlds.worlds().keySet().stream().map(k -> k.identifier().getPath()), b);
    private static final SuggestionProvider<CommandSourceStack> TYPES = (ctx, b) ->
            SharedSuggestionProvider.suggest(Arrays.stream(DimSwapWorlds.Type.values()).map(t -> t.name().toLowerCase(Locale.ROOT)), b);
    private static final SuggestionProvider<CommandSourceStack> MODES = (ctx, b) ->
            SharedSuggestionProvider.suggest(new String[]{"survival", "creative", "adventure", "spectator"}, b);
    private static final SuggestionProvider<CommandSourceStack> RULES = (ctx, b) ->
            SharedSuggestionProvider.suggest(GroupGameRules.allKeys().keySet().stream()
                    .filter(id -> !GroupGameRules.UNSUPPORTED.contains(id)), b);

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("dimswap")
                .requires(src -> true) // each subcommand checks its own node
                .then(Commands.literal("world")
                        .requires(src -> Perms.check(src, "dimswap.command.world", 4))
                        .then(Commands.literal("list").executes(ExtraCommands::worldList))
                        .then(Commands.literal("create")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                                .executes(c -> worldCreate(c, "flat", null))
                                                .then(Commands.argument("type", StringArgumentType.word()).suggests(TYPES)
                                                        .executes(c -> worldCreate(c, StringArgumentType.getString(c, "type"), null))
                                                        .then(Commands.argument("gamemode", StringArgumentType.word()).suggests(MODES)
                                                                .executes(c -> worldCreate(c, StringArgumentType.getString(c, "type"),
                                                                        StringArgumentType.getString(c, "gamemode"))))))))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(CREATED)
                                        .executes(c -> Confirm.require(c, "permanently delete the world dimswap:"
                                                + StringArgumentType.getString(c, "name") + " and its files", ExtraCommands::worldDelete)))))
                .then(Commands.literal("gamemode")
                        .requires(src -> Perms.check(src, "dimswap.command.gamemode", 2))
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(ExtraCommands::modeQuery)
                                .then(Commands.argument("gamemode", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"survival", "creative", "adventure", "spectator", "reset"}, b))
                                        .executes(ExtraCommands::modeSet))))
                .then(Commands.literal("difficulty")
                        .requires(src -> Perms.check(src, "dimswap.command.difficulty", 2))
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(ExtraCommands::diffQuery)
                                .then(Commands.argument("difficulty", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"peaceful", "easy", "normal", "hard", "reset"}, b))
                                        .executes(ExtraCommands::diffSet))))
                .then(Commands.literal("editor")
                        .requires(src -> Perms.check(src, "dimswap.command.editor", 4))
                        .executes(ExtraCommands::editorOpen)
                        .then(Commands.literal("stop").executes(ExtraCommands::editorStop)))
                .then(Commands.literal("advancements")
                        .requires(src -> Perms.check(src, "dimswap.command.advancements", 2))
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(ExtraCommands::advQuery)
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"lock", "allow", "reset"}, b))
                                        .executes(ExtraCommands::advSet))))
                .then(Commands.literal("border")
                        .requires(src -> Perms.check(src, "dimswap.command.border", 2))
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(ExtraCommands::borderQuery)
                                .then(Commands.literal("set")
                                        .then(Commands.argument("size", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(1.0, 5.999997E7))
                                                .executes(ExtraCommands::borderSet)))
                                .then(Commands.literal("reset").executes(ExtraCommands::borderReset))))
                .then(Commands.literal("gamerule")
                        .requires(src -> Perms.check(src, "dimswap.command.gamerule", 2))
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(ExtraCommands::ruleList)
                                .then(Commands.argument("rule", IdentifierArgument.id()).suggests(RULES)
                                        .executes(ExtraCommands::ruleQuery)
                                        .then(Commands.argument("value", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"true", "false", "reset"}, b))
                                                .executes(ExtraCommands::ruleSet))))));
    }

    // ── Worlds ───────────────────────────────────────────────────────────────

    private static int worldCreate(CommandContext<CommandSourceStack> ctx, String typeName, String mode) {
        String name = StringArgumentType.getString(ctx, "name");
        String group = StringArgumentType.getString(ctx, "group");
        if (!Config.validGroupName(group)) {
            ctx.getSource().sendFailure(Component.literal("Invalid group name '" + group
                    + "'. Use A-Z a-z 0-9 _ . - (max 32); some names are reserved."));
            return 0;
        }
        if (mode != null && net.minecraft.world.level.GameType.byName(mode, null) == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown gamemode '" + mode + "'. Use survival, creative, adventure or spectator."));
            return 0;
        }
        DimSwapWorlds.Type type = DimSwapWorlds.Type.parse(typeName);
        if (type == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown world type '" + typeName + "'. Use flat or normal."));
            return 0;
        }
        MinecraftServer server = ctx.getSource().getServer();
        // Runs as a queued task so a world is never added mid level-tick (command blocks).
        server.schedule(new TickTask(server.getTickCount(), () -> {
            String err = DimSwapWorlds.create(server, name, type);
            if (err != null) {
                ctx.getSource().sendFailure(Component.literal(err));
                return;
            }
            var key = DimSwapWorlds.keyFor(name);
            try {
                Config.assignDimToGroup(key, group);
                if (mode != null) Config.setGroupGameMode(group, mode);
            } catch (IOException e) {
                DimSwap.LOGGER.error("DimSwap: could not add {} to group {}", key.identifier(), group, e);
                ctx.getSource().sendFailure(Component.literal("World created, but adding it to group '" + group
                        + "' in dimswap.json failed: " + e.getMessage()));
                return;
            }
            me.badpa.dimswap.gamerules.GroupBorder.applyPresets(server);
            ctx.getSource().sendSuccess(() -> Component.literal("Created " + type.name().toLowerCase(Locale.ROOT)
                    + " world " + key.identifier() + " in group '" + group + "'"
                    + (mode != null ? " (default gamemode " + mode + ")" : "") + ". Go there with /dimswap go " + key.identifier()), true);
        }));
        return 1;
    }

    private static int worldDelete(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        MinecraftServer server = ctx.getSource().getServer();
        server.schedule(new TickTask(server.getTickCount(), () -> {
            var key = DimSwapWorlds.keyFor(name);
            String err = DimSwapWorlds.delete(server, name);
            if (err != null) {
                ctx.getSource().sendFailure(Component.literal(err));
                return;
            }
            try {
                Config.unassignDim(key);
            } catch (IOException e) {
                DimSwap.LOGGER.warn("DimSwap: could not remove {} from dimswap.json groups", key.identifier(), e);
            }
            ctx.getSource().sendSuccess(() -> Component.literal("Deleted world " + key.identifier() + "."), true);
        }));
        return 1;
    }

    private static int worldList(CommandContext<CommandSourceStack> ctx) {
        var worlds = DimSwapWorlds.worlds();
        if (worlds.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No DimSwap-created worlds."), false);
            return 0;
        }
        StringBuilder sb = new StringBuilder("DimSwap-created worlds:");
        worlds.forEach((k, t) -> sb.append("\n  ").append(k.identifier()).append(" (")
                .append(t.name().toLowerCase(Locale.ROOT)).append(", group '").append(Config.groupForDim(k)).append("')"));
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return worlds.size();
    }

    // ── Group difficulty ────────────────────────────────────────────────────

    private static int diffQuery(CommandContext<CommandSourceStack> ctx) {
        String group = StringArgumentType.getString(ctx, "group");
        net.minecraft.world.Difficulty d = Config.groupDifficulty(group);
        ctx.getSource().sendSuccess(() -> Component.literal("Difficulty for group '" + group + "': "
                + (d == null ? "server default (" + ctx.getSource().getServer().getWorldData().getDifficulty().getSerializedName() + ")" : d.getSerializedName())), false);
        return 1;
    }

    private static int diffSet(CommandContext<CommandSourceStack> ctx) {
        String group = knownGroup(ctx);
        if (group == null) return 0;
        String value = StringArgumentType.getString(ctx, "difficulty").toLowerCase(Locale.ROOT);
        boolean reset = value.equals("reset");
        if (!reset && net.minecraft.world.Difficulty.byName(value) == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown difficulty '" + value + "'. Use peaceful, easy, normal or hard."));
            return 0;
        }
        try {
            Config.setGroupDifficulty(group, reset ? null : value);
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.literal("Failed to write config/dimswap.json: " + e.getMessage()));
            return 0;
        }
        me.badpa.dimswap.events.DifficultySync.syncAll(ctx.getSource().getServer());
        ctx.getSource().sendSuccess(() -> Component.literal(reset
                ? "Group '" + group + "' now uses the server difficulty."
                : "Group '" + group + "' difficulty set to " + value + "."), true);
        return 1;
    }

    // ── Web editor ──────────────────────────────────────────────────────────

    private static int editorOpen(CommandContext<CommandSourceStack> ctx) {
        MinecraftServer server = ctx.getSource().getServer();
        String token;
        try {
            token = me.badpa.dimswap.editor.EditorServer.open(server);
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.literal("Could not start the editor on port " + Config.editorPort() + ": " + e.getMessage()));
            return 0;
        }
        String host = Config.editorPublicHost();
        boolean guessed = false;
        if (host.isBlank()) {
            host = me.badpa.dimswap.editor.EditorServer.guessHost(server);
            // Singleplayer's 127.0.0.1 is always right; a dedicated server's own
            // address may be a private one that remote admins can't reach.
            guessed = server.isDedicatedServer();
        }
        final boolean hostGuessed = guessed;
        String url = "http://" + host + ":" + Config.editorPort() + "/#t=" + token;
        ctx.getSource().sendSuccess(() -> Component.literal("DimSwap editor: ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(url).withStyle(s -> {
                    s = s.withColor(ChatFormatting.AQUA).withUnderlined(true);
                    // "<server-ip>" isn't a valid URI; only make real addresses clickable.
                    return s.withClickEvent(new net.minecraft.network.chat.ClickEvent.OpenUrl(java.net.URI.create(url)));
                })), false);
        ctx.getSource().sendSuccess(() -> Component.literal("Anyone with this link can edit the config. It expires after 30 minutes idle; running the command again replaces it."
                + (hostGuessed ? " If this address doesn't work from outside, set \"editor\": {\"publicHost\": \"your.server.address\"} in the config." : ""))
                .withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    private static int editorStop(CommandContext<CommandSourceStack> ctx) {
        me.badpa.dimswap.editor.EditorServer.close();
        ctx.getSource().sendSuccess(() -> Component.literal("DimSwap editor stopped."), true);
        return 1;
    }

    // ── Group gamemode ──────────────────────────────────────────────────────

    private static int modeQuery(CommandContext<CommandSourceStack> ctx) {
        String group = StringArgumentType.getString(ctx, "group");
        String mode = Config.groupGameMode(group);
        ctx.getSource().sendSuccess(() -> Component.literal("Default gamemode for group '" + group + "': "
                + (mode == null ? "none (players keep their own)" : mode)), false);
        return 1;
    }

    private static int modeSet(CommandContext<CommandSourceStack> ctx) {
        String group = knownGroup(ctx);
        if (group == null) return 0;
        String mode = StringArgumentType.getString(ctx, "gamemode");
        boolean reset = mode.equals("reset");
        if (!reset && net.minecraft.world.level.GameType.byName(mode, null) == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown gamemode '" + mode + "'."));
            return 0;
        }
        try {
            Config.setGroupGameMode(group, reset ? null : mode);
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.literal("Failed to write config/dimswap.json: " + e.getMessage()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(reset
                ? "Removed default gamemode from group '" + group + "'."
                : "Group '" + group + "' now defaults to " + mode + " (first visit, or every visit if the group doesn't save gamemode)."), true);
        return 1;
    }

    // ── Advancement lock ────────────────────────────────────────────────────

    /** The {@code group} argument if it is a configured group, else null after telling the sender. */
    private static String knownGroup(CommandContext<CommandSourceStack> ctx) {
        String group = StringArgumentType.getString(ctx, "group");
        if (!Config.groups().containsKey(group)) {
            ctx.getSource().sendFailure(Component.literal("Unknown group '" + group + "'. Known: "
                    + String.join(", ", Config.groups().keySet())));
            return null;
        }
        return group;
    }

    private static int advQuery(CommandContext<CommandSourceStack> ctx) {
        String group = knownGroup(ctx);
        if (group == null) return 0;
        boolean locked = Config.advancementsLocked(group);
        ctx.getSource().sendSuccess(() -> Component.literal("Advancements in group '" + group + "': "
                + (locked ? "LOCKED (nobody can earn them there)" : "allowed")), false);
        return locked ? 1 : 0;
    }

    private static int advSet(CommandContext<CommandSourceStack> ctx) {
        String group = knownGroup(ctx);
        if (group == null) return 0;
        String mode = StringArgumentType.getString(ctx, "mode").toLowerCase(Locale.ROOT);
        Boolean value;
        switch (mode) {
            case "lock" -> value = Boolean.TRUE;
            case "allow" -> value = Boolean.FALSE;
            case "reset" -> value = null;
            default -> {
                ctx.getSource().sendFailure(Component.literal("Use lock, allow or reset."));
                return 0;
            }
        }
        try {
            Config.setAdvancementLock(group, value);
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.literal("Failed to write config/dimswap.json: " + e.getMessage()));
            return 0;
        }
        boolean now = Config.advancementsLocked(group);
        ctx.getSource().sendSuccess(() -> Component.literal("Advancements in group '" + group + "' are now "
                + (now ? "locked" : "allowed") + (value == null ? " (default)." : ".")), true);
        return 1;
    }

    // ── World border ────────────────────────────────────────────────────────

    private static int borderQuery(CommandContext<CommandSourceStack> ctx) {
        String group = knownGroup(ctx);
        if (group == null) return 0;
        Config.BorderSettings b = Config.groupBorder(group);
        var firstDim = Config.firstDimOf(group);
        var level = firstDim == null ? null : ctx.getSource().getServer().getLevel(firstDim);
        String now = level == null ? "?" : String.format(Locale.ROOT, "%.0f", level.getWorldBorder().getSize());
        ctx.getSource().sendSuccess(() -> Component.literal("World border of group '" + group + "': "
                + (b == null ? "no preset" : "preset " + String.format(Locale.ROOT, "%.0f", b.size()))
                + ", currently " + now + " blocks. /worldborder inside the group changes all its dimensions."), false);
        return 1;
    }

    private static int borderSet(CommandContext<CommandSourceStack> ctx) {
        String group = knownGroup(ctx);
        if (group == null) return 0;
        double size = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "size");
        try {
            Config.setGroupBorderSize(group, size);
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.literal("Failed to write config/dimswap.json: " + e.getMessage()));
            return 0;
        }
        me.badpa.dimswap.gamerules.GroupBorder.applyPresets(ctx.getSource().getServer());
        ctx.getSource().sendSuccess(() -> Component.literal("World border of group '" + group + "' set to "
                + String.format(Locale.ROOT, "%.0f", size) + " blocks."), true);
        return 1;
    }

    private static int borderReset(CommandContext<CommandSourceStack> ctx) {
        String group = knownGroup(ctx);
        if (group == null) return 0;
        try {
            Config.setGroupBorderSize(group, null);
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.literal("Failed to write config/dimswap.json: " + e.getMessage()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Removed the border preset of group '" + group
                + "'. The current border stays until you change it with /worldborder."), true);
        return 1;
    }

    // ── Gamerules ────────────────────────────────────────────────────────────

    private static void warnIfDisabled(CommandSourceStack src) {
        if (!Config.groupGameRulesEnabled()) {
            src.sendSuccess(() -> Component.literal("Note: per-group gamerules are OFF. Set \"groupGameRules\": {\"enabled\": true} "
                    + "in config/dimswap.json and run /dimswap reload for them to take effect.").withStyle(ChatFormatting.YELLOW), false);
        }
    }

    private static int ruleList(CommandContext<CommandSourceStack> ctx) {
        String group = StringArgumentType.getString(ctx, "group");
        Map<String, String> rules = Config.gameRuleOverrides(group);
        StringBuilder sb = new StringBuilder("Gamerule overrides for group '" + group + "':");
        if (rules.isEmpty()) sb.append(" (none)");
        rules.forEach((k, v) -> sb.append("\n  ").append(k).append(" = ").append(v));
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        warnIfDisabled(ctx.getSource());
        return rules.size();
    }

    private static String ruleId(CommandContext<CommandSourceStack> ctx) {
        return IdentifierArgument.getId(ctx, "rule").toString(); // defaults to minecraft: namespace
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String show(GameRule rule, Object value) {
        return rule.serialize(value);
    }

    private static int ruleQuery(CommandContext<CommandSourceStack> ctx) {
        String group = StringArgumentType.getString(ctx, "group");
        String rule = ruleId(ctx);
        GameRule<?> key = GroupGameRules.allKeys().get(rule);
        if (key == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown gamerule '" + rule + "'."));
            return 0;
        }
        String override = Config.gameRuleOverrides(group).get(rule);
        String global = show(key, ctx.getSource().getServer().getGameRules().get(key));
        var firstDim = Config.firstDimOf(group);
        var level = firstDim == null ? null : ctx.getSource().getServer().getLevel(firstDim);
        String effective = level == null ? "?" : show(key, level.getGameRules().get(key));
        ctx.getSource().sendSuccess(() -> Component.literal(rule + " in group '" + group + "': "
                + (override != null ? override + " (override; global is " + global + ")" : global + " (global)")
                + " — in effect now: " + effective), false);
        warnIfDisabled(ctx.getSource());
        return 1;
    }

    private static int ruleSet(CommandContext<CommandSourceStack> ctx) {
        String group = knownGroup(ctx);
        if (group == null) return 0;
        String rule = ruleId(ctx);
        String value = StringArgumentType.getString(ctx, "value");
        MinecraftServer server = ctx.getSource().getServer();

        GameRule<?> key = GroupGameRules.allKeys().get(rule);
        if (key == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown gamerule '" + rule + "'."));
            return 0;
        }
        boolean reset = value.equals("reset");
        if (!reset) {
            if (GroupGameRules.UNSUPPORTED.contains(rule)) {
                ctx.getSource().sendFailure(Component.literal("'" + rule + "' is global in Minecraft and can't differ per group. Use /gamerule."));
                return 0;
            }
            if (GroupGameRules.parse(key, value) == null) {
                ctx.getSource().sendFailure(Component.literal("Invalid value '" + value + "' for " + rule + "."));
                return 0;
            }
        }
        try {
            Config.setGroupGameRule(group, rule, reset ? null : value);
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.literal("Failed to write config/dimswap.json: " + e.getMessage()));
            return 0;
        }
        if (Config.groupGameRulesEnabled()) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (Config.groupForDim(p.level().dimension()).equals(group)) GroupGameRules.syncClientRules(p);
            }
        }
        ctx.getSource().sendSuccess(() -> Component.literal(reset
                ? "Removed " + rule + " override from group '" + group + "' (uses the global value again)."
                : "Set " + rule + " = " + value + " for group '" + group + "'."), true);
        warnIfDisabled(ctx.getSource());
        return 1;
    }
}
