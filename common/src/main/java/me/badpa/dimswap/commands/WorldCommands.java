package me.badpa.dimswap.commands;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.config.GroupExtras;
import me.badpa.dimswap.data.WorldPoints;
import me.badpa.dimswap.events.DisplayNames;
import me.badpa.dimswap.events.Teleports;
import me.badpa.dimswap.inv.InvEditor;
import me.badpa.dimswap.perm.Perms;
import me.badpa.dimswap.worlds.DimSwapWorlds;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * 1.5 commands: world load/unload/import/info, who, spawn/setspawn, anchors, PvP, access,
 * display names and the inventory editor.
 */
public final class WorldCommands {
    private WorldCommands() {}

    private static final SuggestionProvider<CommandSourceStack> GROUPS = (c, b) ->
            SharedSuggestionProvider.suggest(Config.groups().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> CREATED = (c, b) ->
            SharedSuggestionProvider.suggest(DimSwapWorlds.worlds().keySet().stream().map(k -> k.identifier().getPath()), b);
    private static final SuggestionProvider<CommandSourceStack> ANCHORS = (c, b) ->
            SharedSuggestionProvider.suggest(WorldPoints.anchors().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> TYPES = (c, b) ->
            SharedSuggestionProvider.suggest(Arrays.stream(DimSwapWorlds.Type.values()).map(t -> t.name().toLowerCase(Locale.ROOT)), b);

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("dimswap")
                .then(Commands.literal("world")
                        .requires(src -> Perms.check(src, "dimswap.command.world", 4))
                        .then(Commands.literal("unload").then(Commands.argument("name", StringArgumentType.word()).suggests(CREATED)
                                .executes(c -> worldTask(c, "unload"))))
                        .then(Commands.literal("load").then(Commands.argument("name", StringArgumentType.word()).suggests(CREATED)
                                .executes(c -> worldTask(c, "load"))))
                        .then(Commands.literal("import")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                                .then(Commands.argument("type", StringArgumentType.word()).suggests(TYPES)
                                                        .then(Commands.argument("folder", StringArgumentType.greedyString())
                                                                .executes(WorldCommands::worldImport))))))
                        .then(Commands.literal("info")
                                .executes(c -> worldInfo(c, c.getSource().getLevel()))
                                .then(Commands.argument("dim", DimensionArgument.dimension())
                                        .executes(c -> worldInfo(c, DimensionArgument.getDimension(c, "dim"))))))
                .then(Commands.literal("who")
                        .requires(src -> Perms.check(src, "dimswap.command.who", 0))
                        .executes(WorldCommands::who))
                .then(Commands.literal("spawn")
                        .requires(src -> Perms.check(src, "dimswap.command.spawn", 0))
                        .executes(WorldCommands::spawn))
                .then(Commands.literal("setspawn")
                        .requires(src -> Perms.check(src, "dimswap.command.setspawn", 2))
                        .executes(WorldCommands::setSpawnHere)
                        .then(Commands.literal("reset")
                                .executes(c -> resetSpawn(c, c.getSource().getLevel().dimension()))
                                .then(Commands.argument("dim", DimensionArgument.dimension())
                                        .executes(c -> resetSpawn(c, DimensionArgument.getDimension(c, "dim").dimension())))))
                .then(Commands.literal("anchor")
                        .then(Commands.literal("list")
                                .requires(src -> Perms.check(src, "dimswap.command.anchor.list", 0))
                                .executes(WorldCommands::anchorList))
                        .then(Commands.literal("go")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(ANCHORS)
                                        .executes(WorldCommands::anchorGo)))
                        .then(Commands.literal("set")
                                .requires(src -> Perms.check(src, "dimswap.command.anchor.set", 2))
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(ANCHORS)
                                        .executes(c -> anchorSet(c, false))
                                        .then(Commands.literal("public").executes(c -> anchorSet(c, true)))))
                        .then(Commands.literal("public")
                                .requires(src -> Perms.check(src, "dimswap.command.anchor.set", 2))
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(ANCHORS)
                                        .then(Commands.literal("true").executes(c -> anchorPublic(c, true)))
                                        .then(Commands.literal("false").executes(c -> anchorPublic(c, false)))))
                        .then(Commands.literal("delete")
                                .requires(src -> Perms.check(src, "dimswap.command.anchor.set", 2))
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(ANCHORS)
                                        .executes(WorldCommands::anchorDelete))))
                .then(Commands.literal("pvp")
                        .requires(src -> Perms.check(src, "dimswap.command.pvp", 2))
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(WorldCommands::pvpQuery)
                                .then(Commands.literal("on").executes(c -> pvpSet(c, Boolean.TRUE)))
                                .then(Commands.literal("off").executes(c -> pvpSet(c, Boolean.FALSE)))
                                .then(Commands.literal("reset").executes(c -> pvpSet(c, null)))))
                .then(Commands.literal("access")
                        .requires(src -> Perms.check(src, "dimswap.command.access", 2))
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(WorldCommands::accessQuery)
                                .then(Commands.literal("permission")
                                        .then(Commands.literal("on").executes(c -> accessEdit(c, a -> a.addProperty("permission", true))))
                                        .then(Commands.literal("off").executes(c -> accessEdit(c, a -> a.addProperty("permission", false))))
                                        .then(Commands.argument("level", IntegerArgumentType.integer(0, 4))
                                                .executes(c -> accessEdit(c, a -> {
                                                    a.addProperty("permission", true);
                                                    a.addProperty("permissionLevel", IntegerArgumentType.getInteger(c, "level"));
                                                }))))
                                .then(Commands.literal("maxplayers")
                                        .then(Commands.argument("n", IntegerArgumentType.integer(0))
                                                .executes(c -> accessEdit(c, a -> a.addProperty("maxPlayers", IntegerArgumentType.getInteger(c, "n"))))))
                                .then(Commands.literal("whitelist")
                                        .then(Commands.literal("add").then(Commands.argument("player", StringArgumentType.word())
                                                .executes(c -> accessEdit(c, a -> whitelist(a).add(StringArgumentType.getString(c, "player"))))))
                                        .then(Commands.literal("remove").then(Commands.argument("player", StringArgumentType.word())
                                                .executes(c -> accessEdit(c, a -> removeName(whitelist(a), StringArgumentType.getString(c, "player")))))))
                                .then(Commands.literal("message").then(Commands.argument("text", StringArgumentType.greedyString())
                                        .executes(c -> accessEdit(c, a -> a.addProperty("denyMessage", StringArgumentType.getString(c, "text"))))))
                                .then(Commands.literal("reset").executes(WorldCommands::accessReset))))
                .then(Commands.literal("displayname")
                        .requires(src -> Perms.check(src, "dimswap.command.displayname", 2))
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(WorldCommands::displayQuery)
                                .then(Commands.literal("reset").executes(c -> displaySet(c, null)))
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(c -> displaySet(c, StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("inv")
                        .requires(src -> Perms.check(src, "dimswap.command.inv", 2))
                        .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                        .executes(c -> inv(c, false))
                                        .then(Commands.literal("inventory").executes(c -> inv(c, false)))
                                        .then(Commands.literal("enderchest").executes(c -> inv(c, true)))))));

        if (GroupExtras.spawnCommand()) {
            d.register(Commands.literal("spawn")
                    .requires(src -> Perms.check(src, "dimswap.command.spawn", 0))
                    .executes(WorldCommands::spawn));
            d.register(Commands.literal("setspawn")
                    .requires(src -> Perms.check(src, "dimswap.command.setspawn", 2))
                    .executes(WorldCommands::setSpawnHere));
        }
    }

    private static void ok(CommandContext<CommandSourceStack> c, Component msg, boolean broadcast) {
        c.getSource().sendSuccess(() -> msg, broadcast);
    }

    private static void ok(CommandContext<CommandSourceStack> c, String msg) {
        ok(c, Component.literal(msg), true);
    }

    private static int fail(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendFailure(Component.literal(msg));
        return 0;
    }

    private static boolean knownGroup(CommandContext<CommandSourceStack> c, String group) {
        if (Config.groups().containsKey(group)) return true;
        fail(c, "Unknown group '" + group + "'. Known: " + String.join(", ", Config.groups().keySet()));
        return false;
    }

    // ── worlds ───────────────────────────────────────────────────────────────

    private static int worldTask(CommandContext<CommandSourceStack> c, String what) {
        String name = StringArgumentType.getString(c, "name");
        MinecraftServer server = c.getSource().getServer();
        server.schedule(new TickTask(server.getTickCount(), () -> {
            String err = what.equals("load") ? DimSwapWorlds.load(server, name) : DimSwapWorlds.unload(server, name);
            if (err != null) {
                fail(c, err);
                return;
            }
            if (what.equals("load")) me.badpa.dimswap.gamerules.GroupBorder.applyPresets(server);
            ok(c, (what.equals("load") ? "Loaded " : "Unloaded ") + DimSwapWorlds.keyFor(name).identifier()
                    + (what.equals("unload") ? ". It stays unloaded after restarts until /dimswap world load " + name + "." : "."));
        }));
        return 1;
    }

    private static int worldImport(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "name");
        String group = StringArgumentType.getString(c, "group");
        String typeName = StringArgumentType.getString(c, "type");
        String folder = StringArgumentType.getString(c, "folder").trim();
        if (folder.length() > 1 && folder.startsWith("\"") && folder.endsWith("\"")) folder = folder.substring(1, folder.length() - 1);
        if (!Config.validGroupName(group)) return fail(c, "Invalid group name '" + group + "'.");
        DimSwapWorlds.Type type = DimSwapWorlds.Type.parse(typeName);
        if (type == null) return fail(c, "Unknown world type '" + typeName + "'. Use void, flat or normal (generator for chunks the map doesn't have).");
        MinecraftServer server = c.getSource().getServer();
        Path src = Path.of(folder);
        ok(c, Component.literal("Importing " + src.toAbsolutePath() + " as dimswap:" + name + "...").withStyle(ChatFormatting.GRAY), false);
        server.schedule(new TickTask(server.getTickCount(), () -> {
            String err = DimSwapWorlds.importFolder(server, name, type, src);
            if (err != null) {
                fail(c, err);
                return;
            }
            ResourceKey<Level> key = DimSwapWorlds.keyFor(name);
            try {
                Config.assignDimToGroup(key, group);
            } catch (IOException e) {
                fail(c, "Imported, but adding it to group '" + group + "' failed: " + e.getMessage());
                return;
            }
            me.badpa.dimswap.gamerules.GroupBorder.applyPresets(server);
            ok(c, "Imported " + key.identifier() + " into group '" + group + "'. Go there with /dimswap go " + key.identifier());
        }));
        return 1;
    }

    private static int worldInfo(CommandContext<CommandSourceStack> c, ServerLevel level) {
        ResourceKey<Level> key = level.dimension();
        String group = Config.groupForDim(key);
        DimSwapWorlds.Type type = DimSwapWorlds.worlds().get(key);
        WorldPoints.Point sp = WorldPoints.effectiveSpawn(level);
        boolean custom = WorldPoints.spawn(key) != null;
        Boolean pvp = GroupExtras.pvp(group);
        GroupExtras.Access acc = GroupExtras.access(group);
        MutableComponent m = Component.literal("World " + key.identifier()).withStyle(ChatFormatting.GOLD);
        m.append(Component.literal("\n  Group: ").withStyle(ChatFormatting.GRAY)).append(DisplayNames.label(group))
                .append(Component.literal(" (" + group + ")").withStyle(ChatFormatting.DARK_GRAY));
        line(m, "Made by", type == null ? "vanilla / datapack" : "DimSwap (" + type.name().toLowerCase(Locale.ROOT) + ")");
        line(m, "Players", level.players().size() + namesOf(level.players()));
        line(m, "Loaded chunks", String.valueOf(level.getChunkSource().getLoadedChunksCount()));
        line(m, "Entities", String.valueOf(countEntities(level)));
        line(m, "Spawn", String.format(Locale.ROOT, "%.1f %.1f %.1f%s", sp.x(), sp.y(), sp.z(), custom ? " (setspawn)" : ""));
        line(m, "Border", String.format(Locale.ROOT, "%.0f blocks", level.getWorldBorder().getSize()));
        line(m, "Difficulty", Config.groupDifficulty(group) == null ? "server default" : Config.groupDifficulty(group).getSerializedName());
        line(m, "PvP", pvp == null ? "pvp gamerule (" + (level.isPvpAllowed() ? "on" : "off") + ")" : pvp ? "on" : "off");
        line(m, "Access", acc == null || !acc.restricted() ? "open" : describe(acc));
        line(m, "Time", level.getDefaultClockTime() % 24000 + " (day " + level.getDefaultClockTime() / 24000 + ")");
        ok(c, m, false);
        return 1;
    }

    private static int countEntities(ServerLevel level) {
        int n = 0;
        for (var ignored : level.getAllEntities()) n++;
        return n;
    }

    private static void line(MutableComponent m, String label, String value) {
        m.append(Component.literal("\n  " + label + ": ").withStyle(ChatFormatting.GRAY)).append(Component.literal(value));
    }

    private static String namesOf(List<ServerPlayer> players) {
        if (players.isEmpty()) return "";
        List<String> n = new ArrayList<>();
        for (ServerPlayer p : players) n.add(p.getGameProfile().name());
        return " (" + String.join(", ", n) + ")";
    }

    private static int who(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = c.getSource().getServer();
        MutableComponent m = Component.literal("Players by group:").withStyle(ChatFormatting.GOLD);
        int total = 0;
        for (String group : Config.groups().keySet()) {
            List<String> names = new ArrayList<>();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (group.equals(Config.groupForDim(p.level().dimension()))) {
                    names.add(p.getGameProfile().name() + " (" + p.level().dimension().identifier().getPath() + ")");
                }
            }
            total += names.size();
            m.append(Component.literal("\n  ")).append(DisplayNames.label(group))
                    .append(Component.literal(" [" + names.size() + "]: ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(names.isEmpty() ? "-" : String.join(", ", names)));
        }
        ok(c, m, false);
        return total;
    }

    // ── spawn ────────────────────────────────────────────────────────────────

    private static int spawn(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        WorldPoints.Point s = Teleports.spawnFor(p);
        if (s == null) return fail(c, "This group has no spawn.");
        return Teleports.to(p, c.getSource().getServer(), s) ? 1 : 0;
    }

    private static int setSpawnHere(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        WorldPoints.Point pt = WorldPoints.Point.of(p);
        WorldPoints.setSpawn(pt);
        if (pt.dim().equals(Level.OVERWORLD)) {
            // Keep vanilla's world spawn (new players, compasses, respawn without a bed) in step.
            p.level().setRespawnData(net.minecraft.world.level.storage.LevelData.RespawnData.of(Level.OVERWORLD, p.blockPosition(), p.getYRot(), 0f));
        }
        ok(c, String.format(Locale.ROOT, "Spawn of %s set to %.1f %.1f %.1f.", pt.dim().identifier(), pt.x(), pt.y(), pt.z()));
        return 1;
    }

    private static int resetSpawn(CommandContext<CommandSourceStack> c, ResourceKey<Level> dim) {
        boolean had = WorldPoints.clearSpawn(dim);
        ok(c, had ? "Removed the spawn of " + dim.identifier() + " (world spawn is used again)." : dim.identifier() + " had no spawn set.");
        return had ? 1 : 0;
    }

    // ── anchors ──────────────────────────────────────────────────────────────

    private static int anchorSet(CommandContext<CommandSourceStack> c, boolean isPublic) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(c, "name").toLowerCase(Locale.ROOT);
        if (!WorldPoints.validAnchorName(name)) return fail(c, "Anchor names may only use a-z, 0-9, _ and - (max 32).");
        WorldPoints.setAnchor(name, WorldPoints.Point.of(p), isPublic);
        ok(c, "Anchor '" + name + "' set at your position" + (isPublic ? " (public: anyone can /dimswap anchor go " + name + ")." : "."));
        return 1;
    }

    private static int anchorPublic(CommandContext<CommandSourceStack> c, boolean isPublic) {
        String name = StringArgumentType.getString(c, "name").toLowerCase(Locale.ROOT);
        if (!WorldPoints.setAnchorPublic(name, isPublic)) return fail(c, "No anchor '" + name + "'.");
        ok(c, "Anchor '" + name + "' is now " + (isPublic ? "public." : "private (needs dimswap.anchor." + name + " or op 2)."));
        return 1;
    }

    private static int anchorDelete(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "name").toLowerCase(Locale.ROOT);
        if (!WorldPoints.removeAnchor(name)) return fail(c, "No anchor '" + name + "'.");
        ok(c, "Deleted anchor '" + name + "'.");
        return 1;
    }

    private static boolean mayUseAnchor(CommandSourceStack src, WorldPoints.Anchor a) {
        return a.isPublic() || Perms.check(src, "dimswap.anchor." + a.name(), 2);
    }

    private static int anchorList(CommandContext<CommandSourceStack> c) {
        MutableComponent m = Component.literal("Anchors:").withStyle(ChatFormatting.GOLD);
        int n = 0;
        for (WorldPoints.Anchor a : WorldPoints.anchors().values()) {
            if (!mayUseAnchor(c.getSource(), a)) continue;
            n++;
            WorldPoints.Point p = a.point();
            m.append(Component.literal("\n  " + a.name()).withStyle(s -> s.withColor(ChatFormatting.AQUA)
                            .withClickEvent(new net.minecraft.network.chat.ClickEvent.RunCommand("/dimswap anchor go " + a.name()))))
                    .append(Component.literal(String.format(Locale.ROOT, "  %s %.0f %.0f %.0f%s", p.dim().identifier(), p.x(), p.y(), p.z(),
                            a.isPublic() ? " (public)" : "")).withStyle(ChatFormatting.GRAY));
        }
        if (n == 0) m.append(Component.literal(" (none)").withStyle(ChatFormatting.GRAY));
        ok(c, m, false);
        return n;
    }

    private static int anchorGo(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(c, "name").toLowerCase(Locale.ROOT);
        WorldPoints.Anchor a = WorldPoints.anchor(name);
        if (a == null || !mayUseAnchor(c.getSource(), a)) return fail(c, "No anchor '" + name + "' you can use.");
        return Teleports.to(p, c.getSource().getServer(), a.point()) ? 1 : 0;
    }

    // ── pvp ──────────────────────────────────────────────────────────────────

    private static int pvpQuery(CommandContext<CommandSourceStack> c) {
        String group = StringArgumentType.getString(c, "group");
        Boolean v = GroupExtras.pvp(group);
        ok(c, Component.literal("PvP in group '" + group + "': " + (v == null
                ? "pvp gamerule (" + (c.getSource().getServer().overworld().isPvpAllowed() ? "on" : "off") + ")" : v ? "on" : "off")), false);
        return v == null || v ? 1 : 0;
    }

    private static int pvpSet(CommandContext<CommandSourceStack> c, Boolean value) {
        String group = StringArgumentType.getString(c, "group");
        if (!knownGroup(c, group)) return 0;
        try {
            Config.setGroupValue("groupPvp", group, value == null ? null : new JsonPrimitive(value));
        } catch (IOException e) {
            return fail(c, "Failed to write config/dimswap.json: " + e.getMessage());
        }
        ok(c, "PvP in group '" + group + "' " + (value == null ? "follows the server setting again." : value ? "is on." : "is off."));
        return 1;
    }

    // ── access ───────────────────────────────────────────────────────────────

    private static String describe(GroupExtras.Access a) {
        List<String> parts = new ArrayList<>();
        if (a.permission()) parts.add("needs dimswap.access.<group> (or op " + a.permissionLevel() + ")");
        if (!a.whitelist().isEmpty()) parts.add("whitelist " + a.whitelist());
        if (a.maxPlayers() > 0) parts.add("max " + a.maxPlayers() + " players");
        return String.join(", ", parts);
    }

    private static int accessQuery(CommandContext<CommandSourceStack> c) {
        String group = StringArgumentType.getString(c, "group");
        GroupExtras.Access a = GroupExtras.access(group);
        ok(c, Component.literal("Access to group '" + group + "': " + (a == null || !a.restricted() ? "open to everyone" : describe(a))
                + ". Admins with dimswap.access.bypass (or op 4) always get in."), false);
        return 1;
    }

    private static JsonArray whitelist(JsonObject a) {
        if (!a.has("whitelist") || !a.get("whitelist").isJsonArray()) a.add("whitelist", new JsonArray());
        return a.getAsJsonArray("whitelist");
    }

    private static void removeName(JsonArray arr, String name) {
        for (int i = arr.size() - 1; i >= 0; i--) {
            if (arr.get(i).getAsString().equalsIgnoreCase(name)) arr.remove(i);
        }
    }

    private static int accessEdit(CommandContext<CommandSourceStack> c, java.util.function.Consumer<JsonObject> edit) {
        String group = StringArgumentType.getString(c, "group");
        if (!knownGroup(c, group)) return 0;
        try {
            Config.editFile(root -> {
                if (!root.has("groupAccess") || !root.get("groupAccess").isJsonObject()) root.add("groupAccess", new JsonObject());
                JsonObject all = root.getAsJsonObject("groupAccess");
                if (!all.has(group) || !all.get(group).isJsonObject()) all.add(group, new JsonObject());
                edit.accept(all.getAsJsonObject(group));
            });
        } catch (IOException e) {
            return fail(c, "Failed to write config/dimswap.json: " + e.getMessage());
        }
        GroupExtras.Access a = GroupExtras.access(group);
        ok(c, "Access to group '" + group + "': " + (a == null || !a.restricted() ? "open to everyone" : describe(a)) + ".");
        return 1;
    }

    private static int accessReset(CommandContext<CommandSourceStack> c) {
        String group = StringArgumentType.getString(c, "group");
        try {
            Config.setGroupValue("groupAccess", group, null);
        } catch (IOException e) {
            return fail(c, "Failed to write config/dimswap.json: " + e.getMessage());
        }
        ok(c, "Group '" + group + "' is open to everyone again.");
        return 1;
    }

    // ── display names ────────────────────────────────────────────────────────

    private static int displayQuery(CommandContext<CommandSourceStack> c) {
        String group = StringArgumentType.getString(c, "group");
        String raw = GroupExtras.displayName(group);
        MutableComponent m = Component.literal("Display name of '" + group + "': ");
        m.append(raw == null ? Component.literal("(none)") : DisplayNames.parse(raw));
        if (raw != null) m.append(Component.literal("  " + raw).withStyle(ChatFormatting.DARK_GRAY));
        ok(c, m, false);
        return 1;
    }

    private static int displaySet(CommandContext<CommandSourceStack> c, String name) {
        String group = StringArgumentType.getString(c, "group");
        if (!knownGroup(c, group)) return 0;
        try {
            Config.setGroupValue("displayNames", group, name == null ? null : new JsonPrimitive(name));
        } catch (IOException e) {
            return fail(c, "Failed to write config/dimswap.json: " + e.getMessage());
        }
        DimSwap.afterConfigChange(c.getSource().getServer()); // refresh tab names
        MinecraftServer server = c.getSource().getServer();
        server.getPlayerList().broadcastAll(new net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket(
                java.util.EnumSet.of(net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME),
                server.getPlayerList().getPlayers()));
        if (name == null) ok(c, "Removed the display name of '" + group + "'.");
        else ok(c, Component.literal("Display name of '" + group + "' is now ").append(DisplayNames.parse(name)), true);
        return 1;
    }

    // ── inventory editor ─────────────────────────────────────────────────────

    private static int inv(CommandContext<CommandSourceStack> c, boolean ender) throws CommandSyntaxException {
        ServerPlayer viewer = c.getSource().getPlayerOrException();
        Collection<net.minecraft.server.players.NameAndId> profiles = GameProfileArgument.getGameProfiles(c, "player");
        if (profiles.size() != 1) return fail(c, "Pick exactly one player.");
        String group = StringArgumentType.getString(c, "group");
        if (!knownGroup(c, group)) return 0;
        var who = profiles.iterator().next();
        String err = InvEditor.open(viewer, who.id(), who.name(), group, ender);
        if (err != null) return fail(c, err);
        return 1;
    }
}
