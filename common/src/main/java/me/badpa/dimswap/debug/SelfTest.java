package me.badpa.dimswap.debug;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import me.badpa.dimswap.DimSwap;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.data.StateStore;
import me.badpa.dimswap.events.DimensionChangeHandler;
import me.badpa.dimswap.perm.Perms;
import me.badpa.dimswap.worlds.DimSwapWorlds;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.UUID;

/**
 * Developer self-test, only registered when the JVM runs with {@code -Ddimswap.selftest=true}.
 * {@code /dimswap selftest} spawns a headless bot (a player with a dummy connection), drives it
 * through group swaps and checks the results, so the swap logic can be tested on a dedicated server
 * without a game client. It creates and deletes its own worlds and restores the config afterwards.
 */
public final class SelfTest {
    private SelfTest() {}

    private static int failures;
    private static int checks;

    public static boolean enabled() {
        return Boolean.getBoolean("dimswap.selftest");
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        if (!enabled()) return;
        d.register(Commands.literal("dimswap").then(Commands.literal("selftest")
                .requires(src -> true)
                .executes(ctx -> { pending = true; return 1; })));
    }

    private static volatile boolean pending;

    /** Runs the test on the next tick, outside the command context (nested commands would be deferred). */
    public static void tick(MinecraftServer server) {
        if (pending) {
            pending = false;
            run(server);
        }
    }

    private static void check(String name, boolean ok) {
        checks++;
        if (!ok) failures++;
        DimSwap.LOGGER.info("[SELFTEST] {} {}", ok ? "PASS" : "FAIL", name);
    }

    private static int run(MinecraftServer server) {
        failures = 0;
        checks = 0;
        String savedConfig = null;
        ServerPlayer bot = null;
        try {
            savedConfig = Config.readRaw();
            bot = test(server);
        } catch (Throwable t) {
            DimSwap.LOGGER.error("[SELFTEST] crashed", t);
            failures++;
        } finally {
            try {
                if (bot != null) server.getPlayerList().remove(bot);
                DimSwapWorlds.delete(server, "st_a");
                DimSwapWorlds.delete(server, "st_b");
                DimSwapWorlds.delete(server, "st_c");
                me.badpa.dimswap.data.WorldPoints.removeAnchor("st_anchor");
                server.getPlayerList().deop(new GameProfile(UUID.nameUUIDFromBytes("dimswap-selftest-bot".getBytes()), "SelfTestBot"));
                if (savedConfig != null) {
                    Config.writeRaw(savedConfig);
                    Config.load();
                }
            } catch (Throwable t) {
                DimSwap.LOGGER.error("[SELFTEST] cleanup failed", t);
            }
        }
        DimSwap.LOGGER.info("[SELFTEST] DONE {} checks, {} failures", checks, failures);
        return failures;
    }

    private static ServerPlayer test(MinecraftServer server) throws Exception {
        // ── setup: two worlds in one non-default group ──────────────────────
        check("create st_a", DimSwapWorlds.create(server, "st_a", DimSwapWorlds.Type.FLAT) == null);
        check("create st_b", DimSwapWorlds.create(server, "st_b", DimSwapWorlds.Type.FLAT) == null);
        ResourceKey<Level> a = DimSwapWorlds.keyFor("st_a");
        ResourceKey<Level> b = DimSwapWorlds.keyFor("st_b");
        Config.assignDimToGroup(a, "selftest");
        Config.assignDimToGroup(b, "selftest");
        check("group assigned", Config.groupForDim(a).equals("selftest") && Config.groupForDim(b).equals("selftest"));
        ServerLevel lvlA = server.getLevel(a);
        ServerLevel lvlB = server.getLevel(b);
        ServerLevel over = server.overworld();

        // ── bot ──────────────────────────────────────────────────────────────
        ServerPlayer bot = spawnBot(server);
        check("bot in overworld", bot.level() == over);
        check("bot active group recorded", "default".equals(StateStore.getActive(bot)));

        // ── swap isolation ───────────────────────────────────────────────────
        bot.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
        bot.giveExperienceLevels(10);
        bot.containerMenu.setCarried(new ItemStack(Items.EMERALD, 3)); // cursor stack must not leak
        go(bot, lvlA);
        check("moved to st_a", bot.level() == lvlA);
        check("first visit: inventory empty", bot.getInventory().countItem(Items.DIAMOND) == 0);
        check("first visit: cursor empty", bot.containerMenu.getCarried().isEmpty());
        check("first visit: xp wiped", bot.experienceLevel == 0);
        check("active group switched", "selftest".equals(StateStore.getActive(bot)));
        bot.getInventory().setItem(1, new ItemStack(Items.APPLE, 2));
        go(bot, over);
        check("back: diamonds restored", bot.getInventory().countItem(Items.DIAMOND) == 5);
        check("back: cursor stack saved with the group", bot.getInventory().countItem(Items.EMERALD) == 3);
        check("back: apples stayed in st_a", bot.getInventory().countItem(Items.APPLE) == 0);
        check("back: xp restored", bot.experienceLevel == 10);

        // same group travel keeps state
        go(bot, lvlA);
        go(bot, lvlB);
        check("st_a -> st_b keeps apples", bot.getInventory().countItem(Items.APPLE) == 2);

        // ── optional accessory-slot mods (whatever this loader/version has loaded) ──
        for (me.badpa.dimswap.compat.SlotCompat sc : me.badpa.dimswap.platform.Platform.get().slotCompats()) {
            if (!sc.enabled(Config.saveForGroup("default"))) continue;
            try {
                net.minecraft.nbt.Tag saved = sc.save(bot);
                check(sc.tagKey() + " save returns data", saved != null);
                sc.clear(bot);
                sc.load(bot, saved);
                check(sc.tagKey() + " clear/load round trip", true);
            } catch (Throwable t) {
                DimSwap.LOGGER.error("[SELFTEST] {} compat threw", sc.tagKey(), t);
                check(sc.tagKey() + " clear/load round trip", false);
            }
        }

        // ── Relics in a Curios slot stays with its group (only when both mods are loaded) ──
        var belt = ResourceLocation.parse("relics:hunting_belt");
        for (me.badpa.dimswap.compat.SlotCompat sc : me.badpa.dimswap.platform.Platform.get().slotCompats()) {
            if (!"curios".equalsIgnoreCase(sc.tagKey()) || !sc.enabled(Config.saveForGroup("default"))
                    || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(belt)) continue;
            go(bot, over);
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                    "curios replace belt 0 SelfTestBot with relics:hunting_belt");
            java.util.function.BooleanSupplier hasBelt = () -> {
                net.minecraft.nbt.Tag t = sc.save(bot);
                return t != null && t.toString().contains("relics:hunting_belt");
            };
            check("Relics: belt equipped in Curios slot", hasBelt.getAsBoolean());
            sc.settle(bot); // as if Curios had ticked (and synced the client) with the belt on
            go(bot, lvlA);
            check("Relics: belt not carried into another group", !hasBelt.getAsBoolean());
            // Curios must still see the belt leave, so its next tick runs unequip and resyncs the client
            check("Curios: removed curio is pending a resync after the swap", sc.pendingChanges(bot) > 0);
            go(bot, over);
            check("Relics: belt back in its own group", hasBelt.getAsBoolean());
            sc.clear(bot);
            go(bot, lvlA);
        }

        // ── LuckPerms dimswap:group context (only when LuckPerms is loaded) ──
        if (me.badpa.dimswap.platform.Platform.get().isModLoaded("luckperms")) {
            ResourceKey<Level> botWas = bot.level().dimension();
            go(bot, over);
            LuckPermsCheck.run(bot, () -> go(bot, lvlA), () -> go(bot, over));
            go(bot, server.getLevel(botWas));
        }

        // ── FTB Ranks dimswap_group condition (only when FTB Ranks is loaded) ──
        if (me.badpa.dimswap.perm.FtbRanksCompat.loaded()) {
            ResourceKey<Level> botWas = bot.level().dimension();
            go(bot, over);
            FtbRanksCheck.run(bot, () -> go(bot, lvlA), () -> go(bot, over));
            go(bot, server.getLevel(botWas));
        }

        testEditor(server, bot);

        // ── Axiom use-in-creative (only when Axiom is loaded) ──
        if (me.badpa.dimswap.platform.Platform.get().isModLoaded("axiom")) {
            java.lang.reflect.Method axiomIsOp = null;
            for (var m : Class.forName("com.moulberry.axiom.AxiomServer").getDeclaredMethods()) {
                if (m.getName().equals("isOp") && m.getParameterCount() == 1) axiomIsOp = m;
            }
            check("Axiom: isOp found", axiomIsOp != null);
            if (axiomIsOp != null) {
                axiomIsOp.setAccessible(true);
                var mode = bot.gameMode.getGameModeForPlayer();
                bot.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                check("Axiom: non-op in creative is not op by default", !(Boolean) axiomIsOp.invoke(null, bot));
                cfg(r -> r.addProperty("axiomUseInCreative", true));
                check("Axiom: axiomUseInCreative gives a creative non-op full Axiom", (Boolean) axiomIsOp.invoke(null, bot));
                bot.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                check("Axiom: but not in survival", !(Boolean) axiomIsOp.invoke(null, bot));
                cfg(r -> r.remove("axiomUseInCreative"));
                bot.setGameMode(mode);
            }
        }

        // ── advancement lock ─────────────────────────────────────────────────
        AdvancementHolder adv = server.getAdvancements().get(ResourceLocation.parse("minecraft:story/root"));
        check("advancement found", adv != null);
        if (adv != null) {
            String crit = adv.value().criteria().keySet().iterator().next();
            check("selftest group locked by default", Config.advancementsLocked("selftest"));
            check("default group not locked", !Config.advancementsLocked("default"));
            check("award refused in locked group", !bot.getAdvancements().award(adv, crit));
            go(bot, over);
            check("award allowed in overworld group", bot.getAdvancements().award(adv, crit));
            bot.getAdvancements().revoke(adv, crit);
            Config.setAdvancementLock("selftest", false);
            go(bot, lvlA);
            check("award allowed once unlocked", bot.getAdvancements().award(adv, crit));
            bot.getAdvancements().revoke(adv, crit);
            Config.setAdvancementLock("selftest", null);
            check("lock back to default", Config.advancementsLocked("selftest"));
        }

        // ── reconcile: dimension moved to another group while the player stands in it ──
        go(bot, over);
        bot.getInventory().setItem(2, new ItemStack(Items.GOLD_INGOT, 7));
        Config.assignDimToGroup(over.dimension(), "selftest"); // overworld now belongs to "selftest" (!)
        DimSwap.afterConfigChange(server);
        check("reconcile: live state moved to the new group", "selftest".equals(StateStore.getActive(bot)));
        check("reconcile: old group's items saved", StateStore.load(bot, "default") != null);
        check("reconcile: new group's state applied", bot.getInventory().countItem(Items.GOLD_INGOT) == 0
                && bot.getInventory().countItem(Items.APPLE) == 2);
        Config.assignDimToGroup(over.dimension(), "default");
        DimSwap.afterConfigChange(server);
        check("reconcile back", "default".equals(StateStore.getActive(bot)) && bot.getInventory().countItem(Items.GOLD_INGOT) == 7);

        // ── world border ─────────────────────────────────────────────────────
        double before = over.getWorldBorder().getSize();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(lvlA), "worldborder set 300");
        check("worldborder: st_a changed", lvlA.getWorldBorder().getSize() == 300);
        check("worldborder: st_b (same group) follows", lvlB.getWorldBorder().getSize() == 300);
        check("worldborder: overworld untouched", over.getWorldBorder().getSize() == before);
        Config.setGroupBorderSize("selftest", 123.0);
        me.badpa.dimswap.gamerules.GroupBorder.applyPresets(server);
        check("border preset applied to group", lvlA.getWorldBorder().getSize() == 123 && lvlB.getWorldBorder().getSize() == 123);
        Config.setGroupBorderSize("selftest", null);

        // ── permissions fallback (no LuckPerms here: op levels decide) ───────
        CommandSourceStack console = server.createCommandSourceStack();
        check("perms: console passes level 4", Perms.check(console, "dimswap.command.world", 4));
        CommandSourceStack botSrc = bot.createCommandSourceStack();
        check("perms: non-op bot fails level 2", !Perms.check(botSrc, "dimswap.command.go", 2));
        check("perms: non-op bot passes level 0 (aliases)", Perms.check(botSrc, "dimswap.alias.x", 0));

        testMultiverseFeatures(server, bot, lvlA, lvlB, over);

        // ── config safety ────────────────────────────────────────────────────
        boolean rejected = false;
        try {
            Config.writeRaw("{\"groups\":{\"x\":[\"a:b\"]},\"aliases\":[{\"name\":\"q\",\"group\":\"x\",\"permissionLevel\":\"nope\"}]}");
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        check("invalid config rejected on save", rejected);
        check("groups intact after rejected save", Config.groups().containsKey("selftest") && Config.groupForDim(a).equals("selftest"));
        Config.writeRaw("{\"groups\":{\"ReturnContext\":[\"minecraft:overworld\"],\"ok\":[\"dimswap:st_a\"]}}");
        check("reserved group name skipped", !Config.groups().containsKey("ReturnContext") && Config.groups().containsKey("ok"));

        return bot;
    }

    /** In-game editor, server side: chunking, sessions, permission, save, validation, conflicts. */
    private static void testEditor(MinecraftServer server, ServerPlayer bot) throws Exception {
        // chunking
        String big = "{\"t\":\"x\",\"pad\":\"" + "é".repeat(40_000) + "\"}";
        var parts = me.badpa.dimswap.editor.EditorWire.split(7, false, big);
        var asm = new me.badpa.dimswap.editor.EditorWire.Assembler();
        String back = null;
        for (var p : parts) back = asm.accept(p);
        check("Editor: a large message splits into chunks under 32 KiB and comes back whole",
                parts.size() > 2 && parts.stream().allMatch(p -> p.data().length <= 30_000) && big.equals(back));
        boolean outOfOrder = false;
        try {
            asm.accept(parts.get(1));
        } catch (IllegalArgumentException e) {
            outOfOrder = true;
        }
        check("Editor: a chunk out of order is refused", outOfOrder);
        boolean tooBig = false;
        try {
            me.badpa.dimswap.editor.EditorWire.split(1, false, "x".repeat(me.badpa.dimswap.editor.EditorWire.MAX_MESSAGE + 1));
        } catch (IllegalArgumentException e) {
            tooBig = true;
        }
        check("Editor: messages over 1 MiB are refused", tooBig);

        java.util.List<com.google.gson.JsonObject> got = new java.util.ArrayList<>();
        me.badpa.dimswap.editor.EditorSessions.testSink = (p, m) -> got.add(m);
        server.getPlayerList().op(bot.getGameProfile());
        try {
            me.badpa.dimswap.editor.EditorSessions.open(bot);
            com.google.gson.JsonObject open = got.isEmpty() ? null : got.get(got.size() - 1);
            check("Editor: open sends config, hash, dimensions and gamerules", open != null && "open".equals(open.get("t").getAsString())
                    && open.get("config").isJsonObject() && open.has("hash")
                    && open.getAsJsonObject("meta").getAsJsonArray("dimensions").size() >= 3
                    && open.getAsJsonObject("meta").getAsJsonObject("gamerules").size() > 10);
            String hash = open == null ? "" : open.get("hash").getAsString();
            long session = me.badpa.dimswap.editor.EditorSessions.testSession(bot);

            // a packet from another session is refused
            got.clear();
            me.badpa.dimswap.editor.EditorSessions.receive(bot, me.badpa.dimswap.editor.EditorWire.split(session + 1, false, "{\"t\":\"players\"}").get(0));
            check("Editor: a packet with the wrong session id is refused", got.size() == 1 && "closed".equals(got.get(0).get("t").getAsString()));

            // a whole message over the wire (chunk -> handler)
            got.clear();
            me.badpa.dimswap.editor.EditorSessions.receive(bot, me.badpa.dimswap.editor.EditorWire.split(session, false, "{\"t\":\"players\"}").get(0));
            check("Editor: players request answered", got.size() == 1 && "players".equals(got.get(0).get("t").getAsString())
                    && got.get(0).getAsJsonArray("players").size() >= 1);

            // valid save
            com.google.gson.JsonObject cfgNow = com.google.gson.JsonParser.parseString(Config.readRaw()).getAsJsonObject();
            boolean prefixBefore = me.badpa.dimswap.config.GroupExtras.chatPrefix();
            cfgNow.addProperty("chatPrefix", !prefixBefore);
            cfgNow.addProperty("selftestUnknownKey", "kept");
            got.clear();
            com.google.gson.JsonObject save = new com.google.gson.JsonObject();
            save.addProperty("t", "save");
            save.addProperty("base", hash);
            save.add("config", cfgNow);
            me.badpa.dimswap.editor.EditorSessions.testHandle(bot, save);
            com.google.gson.JsonObject r = got.isEmpty() ? new com.google.gson.JsonObject() : got.get(0);
            check("Editor: a valid save is applied at once", r.has("ok") && r.get("ok").getAsBoolean()
                    && me.badpa.dimswap.config.GroupExtras.chatPrefix() == !prefixBefore
                    && Config.readRaw().contains("selftestUnknownKey")
                    && java.nio.file.Files.exists(Config.path().resolveSibling("dimswap.json.bak")));
            String newHash = r.has("hash") ? r.get("hash").getAsString() : "";

            // too fast
            got.clear();
            me.badpa.dimswap.editor.EditorSessions.testHandle(bot, save);
            check("Editor: saving twice within a second is refused", got.size() == 1 && !got.get(0).get("ok").getAsBoolean()
                    && got.get(0).get("error").getAsString().contains("fast"));
            Thread.sleep(1100);

            // stale base hash -> conflict, nothing written
            got.clear();
            com.google.gson.JsonObject stale = save.deepCopy();
            stale.addProperty("base", hash);
            stale.getAsJsonObject("config").addProperty("chatPrefix", prefixBefore);
            me.badpa.dimswap.editor.EditorSessions.testHandle(bot, stale);
            check("Editor: a save based on an old config is a conflict and changes nothing", got.size() == 1 && got.get(0).has("conflict")
                    && me.badpa.dimswap.config.GroupExtras.chatPrefix() == !prefixBefore);
            Thread.sleep(1100);

            // invalid config -> error, nothing written
            got.clear();
            com.google.gson.JsonObject bad = save.deepCopy();
            bad.addProperty("base", newHash);
            bad.getAsJsonObject("config").add("groups", new com.google.gson.JsonArray());
            String before = Config.readRaw();
            me.badpa.dimswap.editor.EditorSessions.testHandle(bot, bad);
            check("Editor: an invalid config is refused and the file is unchanged", got.size() == 1 && !got.get(0).get("ok").getAsBoolean()
                    && got.get(0).has("error") && before.equals(Config.readRaw()));
            Thread.sleep(1100);

            // permission lost mid-session
            server.getPlayerList().deop(bot.getGameProfile());
            got.clear();
            me.badpa.dimswap.editor.EditorSessions.receive(bot, me.badpa.dimswap.editor.EditorWire.split(session, false, "{\"t\":\"players\"}").get(0));
            check("Editor: losing permission ends the session", got.size() == 1 && "closed".equals(got.get(0).get("t").getAsString())
                    && me.badpa.dimswap.editor.EditorSessions.testSession(bot) == 0);
        } finally {
            me.badpa.dimswap.editor.EditorSessions.testSink = null;
            server.getPlayerList().deop(bot.getGameProfile());
            cfg(r -> { r.remove("selftestUnknownKey"); r.remove("chatPrefix"); });
        }
        check("Editor: a client without DimSwap is detected", !me.badpa.dimswap.editor.EditorSessions.clientHasEditor(bot));

        // aliases apply live
        var root = server.getCommands().getDispatcher().getRoot();
        cfg(r -> {
            if (!r.has("aliases")) r.add("aliases", new com.google.gson.JsonArray());
            r.getAsJsonArray("aliases").add(obj("{\"name\":\"stlivealias\",\"group\":\"default\"}"));
        });
        DimSwap.afterConfigChange(server);
        boolean added = root.getChild("stlivealias") != null;
        cfg(r -> {
            var a = r.getAsJsonArray("aliases");
            for (int i = a.size() - 1; i >= 0; i--) if ("stlivealias".equals(a.get(i).getAsJsonObject().get("name").getAsString())) a.remove(i);
        });
        DimSwap.afterConfigChange(server);
        check("Aliases: added and removed live, no restart", added && root.getChild("stlivealias") == null
                && root.getChild("dimswap") != null);
    }

    private static void cfg(java.util.function.Consumer<com.google.gson.JsonObject> edit) throws java.io.IOException {
        Config.editFile(edit::accept);
    }

    private static com.google.gson.JsonObject obj(String json) {
        return com.google.gson.JsonParser.parseString(json).getAsJsonObject();
    }

    private static void testMultiverseFeatures(MinecraftServer server, ServerPlayer bot, ServerLevel lvlA, ServerLevel lvlB,
                                               ServerLevel over) throws Exception {
        go(bot, over);
        // ── W6 spawn ─────────────────────────────────────────────────────────
        me.badpa.dimswap.data.WorldPoints.setSpawn(new me.badpa.dimswap.data.WorldPoints.Point(lvlA.dimension(), 5.5, 70, 6.5, 90f, 0f));
        var gs = me.badpa.dimswap.events.Teleports.groupSpawn(server, "selftest");
        check("W6 group spawn uses setspawn", gs != null && gs.dim().equals(lvlA.dimension()) && gs.x() == 5.5 && gs.z() == 6.5);
        var rs = me.badpa.dimswap.events.RespawnHandler.resolveGroupSpawn(server, bot, "selftest");
        check("W6 respawn falls back to group spawn", rs != null && rs.newLevel() == lvlA && rs.pos().x == 5.5);

        // ── W7 anchors ───────────────────────────────────────────────────────
        me.badpa.dimswap.data.WorldPoints.setAnchor("st_anchor",
                new me.badpa.dimswap.data.WorldPoints.Point(lvlB.dimension(), 3.5, 90, 3.5, 0f, 0f), false);
        check("W7 anchor stored", me.badpa.dimswap.data.WorldPoints.anchor("ST_ANCHOR") != null);
        me.badpa.dimswap.events.Teleports.to(bot, server, me.badpa.dimswap.data.WorldPoints.anchor("st_anchor").point());
        check("W7 anchor teleport", bot.level() == lvlB && Math.abs(bot.getX() - 3.5) < 0.01);
        go(bot, over);

        // ── W13 access ───────────────────────────────────────────────────────
        cfg(r -> r.add("groupAccess", obj("{\"selftest\":{\"whitelist\":[\"nobody\"]}}")));
        go(bot, lvlA);
        check("W13 whitelist blocks entry", bot.level() == over);
        cfg(r -> r.add("groupAccess", obj("{\"selftest\":{\"maxPlayers\":5}}")));
        go(bot, lvlA);
        check("W13 room left: entry allowed", bot.level() == lvlA);
        cfg(r -> r.remove("groupAccess"));

        // ── per-group time and weather ───────────────────────────────────────
        {
            var src = server.createCommandSourceStack().withSuppressedOutput();
            long overTime = over.getDayTime();
            boolean overRain = over.getLevelData().isRaining();
            server.getCommands().performPrefixedCommand(src.withLevel(lvlA), "time set 6000");
            check("clock: /time in a group sets that group", lvlA.getDayTime() == 6000);
            check("clock: same group follows", lvlB.getDayTime() == 6000);
            check("clock: overworld untouched", over.getDayTime() == overTime);
            server.getCommands().performPrefixedCommand(src.withLevel(lvlA), overRain ? "weather clear" : "weather rain");
            check("weather: /weather in a group sets that group", lvlA.getLevelData().isRaining() != overRain);
            check("weather: same group follows", lvlB.getLevelData().isRaining() != overRain);
            check("weather: overworld untouched", over.getLevelData().isRaining() == overRain);
            server.getCommands().performPrefixedCommand(src.withLevel(over), "time set 1234");
            check("clock: /time in overworld leaves the group alone", lvlA.getDayTime() == 6000 && over.getDayTime() == 1234);
            check("clock: overworld group has no separate clock", me.badpa.dimswap.gamerules.GroupClock.time(over.dimension()) == null);
            cfg(r -> r.add("groupGameRules", obj("{\"enabled\":true,\"rules\":{\"selftest\":{\"doDaylightCycle\":\"false\",\"doWeatherCycle\":\"false\"}}}")));
            check("rules: daylight off in group only", !lvlA.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)
                    && over.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT));
            check("rules: weather cycle off in group only", !lvlA.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE)
                    && over.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE));
            cfg(r -> r.remove("groupGameRules"));
            cfg(r -> r.add("groupGameRules", obj("{\"enabled\":false}")));
            check("clock: per-group off shares the overworld clock", lvlA.getDayTime() == over.getDayTime());
            cfg(r -> r.remove("groupGameRules"));
            check("clock: back on reseeds from the overworld", lvlA.getDayTime() == over.getDayTime());
            server.getCommands().performPrefixedCommand(src.withLevel(over), "time set " + overTime);
            server.getCommands().performPrefixedCommand(src.withLevel(over), overRain ? "weather rain" : "weather clear");
        }

        // ── W9 pvp ───────────────────────────────────────────────────────────
        cfg(r -> r.add("groupPvp", obj("{\"selftest\":false}")));
        check("W9 pvp off in group", !bot.canHarmPlayer(bot));
        go(bot, over);
        check("W9 pvp follows server elsewhere", bot.canHarmPlayer(bot) == server.isPvpAllowed());
        cfg(r -> r.remove("groupPvp"));

        // ── W17 display name ─────────────────────────────────────────────────
        cfg(r -> r.add("displayNames", obj("{\"selftest\":\"&bTestland\"}")));
        go(bot, lvlA);
        check("W17 chat prefix", bot.getDisplayName().getString().startsWith("[Testland] "));
        check("W17 tab name", bot.getTabListDisplayName() != null && bot.getTabListDisplayName().getString().contains("Testland"));
        go(bot, over);
        check("W17 no prefix in default group", !bot.getDisplayName().getString().startsWith("["));
        cfg(r -> r.remove("displayNames"));

        // ── I7 attributes ────────────────────────────────────────────────────
        cfg(r -> { if (!r.has("save")) r.add("save", new com.google.gson.JsonObject()); r.getAsJsonObject("save").addProperty("attributes", true); });
        var maxHp = bot.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        maxHp.setBaseValue(30);
        StateStore.clear(bot, "selftest"); // a snapshot from before the flag has no attributes (kept as-is)
        go(bot, lvlA);
        check("I7 fresh max health in other group", bot.getMaxHealth() == 20f);
        maxHp = bot.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        maxHp.setBaseValue(24);
        go(bot, over);
        check("I7 max health restored", bot.getMaxHealth() == 30f);
        go(bot, lvlA);
        check("I7 group's own max health restored", bot.getMaxHealth() == 24f);
        go(bot, over);
        bot.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(20);
        cfg(r -> { if (!r.has("save")) r.add("save", new com.google.gson.JsonObject()); r.getAsJsonObject("save").addProperty("attributes", false); });

        // ── P1/P2 nether copy ────────────────────────────────────────────────
        cfg(r -> r.add("groupPortals", obj("{\"selftest\":{\"nether\":\"dimswap:st_b\",\"overworld\":\"dimswap:st_a\"}}")));
        go(bot, lvlA);
        bot.teleportTo(lvlA, 40.5, 80, 56.5, 0f, 0f); // inside the 123-block border set above
        me.badpa.dimswap.events.GroupPortals.ExitPortal fake = (dest, e, pos, exit, toNether, border) ->
                new DimensionTransition(dest, Vec3.atBottomCenterOf(exit), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING);
        var r1 = me.badpa.dimswap.events.GroupPortals.nether(lvlA, bot, bot.blockPosition(), fake);
        check("P1 overworld -> nether copy", r1 != null && r1.transition() != null && r1.transition().newLevel() == lvlB);
        check("P2 scaled 1/8", r1 != null && r1.transition() != null && Math.abs(r1.transition().pos().x - 5.5) < 1 && Math.abs(r1.transition().pos().z - 7.5) < 1);
        go(bot, lvlB);
        bot.teleportTo(lvlB, 5.5, 80, 7.5, 0f, 0f);
        var r2 = me.badpa.dimswap.events.GroupPortals.nether(lvlB, bot, bot.blockPosition(), fake);
        check("P1 nether copy -> group overworld", r2 != null && r2.transition() != null && r2.transition().newLevel() == lvlA);
        if (r2 != null && r2.transition() != null) DimSwap.LOGGER.info("[SELFTEST] P2 from {} {} -> {}", bot.getX(), bot.getZ(), r2.transition().pos());
        check("P2 scaled x8", r2 != null && r2.transition() != null && Math.abs(r2.transition().pos().x - 44.5) < 1 && Math.abs(r2.transition().pos().z - 60.5) < 1);
        check("P1 default group untouched", me.badpa.dimswap.events.GroupPortals.nether(over, bot, bot.blockPosition(), fake) == null);

        // ── P3 end copy ──────────────────────────────────────────────────────
        cfg(r -> r.add("groupPortals", obj("{\"selftest\":{\"end\":\"dimswap:st_b\",\"overworld\":\"dimswap:st_a\"}}")));
        var e1 = me.badpa.dimswap.events.GroupPortals.end(lvlA, bot);
        check("P3 end portal -> end copy platform", e1 != null && e1.transition() != null && e1.transition().newLevel() == lvlB
                && lvlB.getBlockState(ServerLevel.END_SPAWN_POINT.below(2)).is(net.minecraft.world.level.block.Blocks.OBSIDIAN));
        var e2 = me.badpa.dimswap.events.GroupPortals.end(lvlB, bot);
        check("P3 end copy exit -> group spawn", e2 != null && e2.transition() != null && e2.transition().newLevel() == lvlA);
        cfg(r -> r.remove("groupPortals"));

        // ── P5 sign portal ───────────────────────────────────────────────────
        go(bot, lvlA);
        server.getPlayerList().op(bot.getGameProfile());
        net.minecraft.core.BlockPos sp = new net.minecraft.core.BlockPos(2, 70, 2);
        lvlA.setBlockAndUpdate(sp, net.minecraft.world.level.block.Blocks.OAK_SIGN.defaultBlockState());
        var sign = (net.minecraft.world.level.block.entity.SignBlockEntity) lvlA.getBlockEntity(sp);
        sign.setText(sign.getText(true).setMessage(0, Component.literal("[dimswap]")).setMessage(1, Component.literal("anchor:st_anchor")), true);
        me.badpa.dimswap.events.SignPortals.onWritten(bot, sign, true);
        check("P5 sign activated (waxed)", sign.isWaxed());
        bot.teleportTo(lvlA, 2.5, 70, 4.5, 180f, 0f);
        check("P5 sign use", me.badpa.dimswap.events.SignPortals.use(bot, sign) && bot.level() == lvlB);
        server.getPlayerList().deop(bot.getGameProfile());

        // ── I3 inventory editor (a snapshot) ─────────────────────────────────
        go(bot, lvlA);
        String err = me.badpa.dimswap.inv.InvEditor.open(bot, bot.getGameProfile(), "default", false);
        check("I3 editor opened", err == null && bot.containerMenu instanceof net.minecraft.world.inventory.ChestMenu);
        if (err == null) {
            var box = ((net.minecraft.world.inventory.ChestMenu) bot.containerMenu).getContainer();
            check("I3 snapshot items shown", box.getItem(0).is(Items.DIAMOND) && box.getItem(0).getCount() == 5);
            box.setItem(5, new ItemStack(Items.STICK, 9));
            bot.closeContainer();
            go(bot, over);
            check("I3 edit written back", bot.getInventory().getItem(5).is(Items.STICK) && bot.getInventory().getItem(5).getCount() == 9);
            bot.getInventory().setItem(5, ItemStack.EMPTY);
        }

        // ── W4 unload / load, W2 import ──────────────────────────────────────
        check("W4 unload", DimSwapWorlds.unload(server, "st_a") == null && server.getLevel(lvlA.dimension()) == null);
        java.nio.file.Path src = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("dimensions").resolve("dimswap").resolve("st_a");
        String imp = DimSwapWorlds.importFolder(server, "st_c", DimSwapWorlds.Type.VOID, src);
        check("W2 import ok: " + imp, imp == null);
        ServerLevel lvlC = server.getLevel(DimSwapWorlds.keyFor("st_c"));
        check("W2 imported chunks present", lvlC != null
                && lvlC.getBlockState(new net.minecraft.core.BlockPos(0, -64, 0)).is(net.minecraft.world.level.block.Blocks.BEDROCK));
        check("W2 void beyond the map", lvlC != null
                && lvlC.getBlockState(new net.minecraft.core.BlockPos(4000, -64, 4000)).isAir());
        check("W4 load", DimSwapWorlds.load(server, "st_a") == null && server.getLevel(lvlA.dimension()) != null);
    }

    /** Teleport like a command would (not a portal), which runs the same hooks as a real swap. */
    private static void go(ServerPlayer p, ServerLevel to) {
        p.changeDimension(new DimensionTransition(to, new Vec3(0.5, 80, 0.5), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING));
    }

    private static ServerPlayer spawnBot(MinecraftServer server) {
        GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes("dimswap-selftest-bot".getBytes()), "SelfTestBot");
        ClientInformation info = ClientInformation.createDefault();
        ServerPlayer bot = new ServerPlayer(server, server.overworld(), profile, info);
        DummyConnection connection = new DummyConnection();
        new io.netty.channel.embedded.EmbeddedChannel(connection); // gives the connection a channel (NeoForge reads attributes from it)
        try {
            server.getPlayerList().placeNewPlayer(connection, bot, new CommonListenerCookie(profile, 0, info, false));
        } catch (Throwable t) {
            // Mods that send their own payloads on join (e.g. Curios) refuse a connection that never negotiated them.
            DimSwap.LOGGER.warn("[SELFTEST] ignoring join error from another mod: {}", t.toString());
            if (!server.getPlayerList().getPlayers().contains(bot)) throw new RuntimeException(t);
        }
        return bot;
    }

    /** LuckPerms types live here so they only load when LuckPerms is installed. */
    private static final class LuckPermsCheck {
        static void run(ServerPlayer bot, Runnable toSelftest, Runnable toDefault) {
            var lp = net.luckperms.api.LuckPermsProvider.get();
            var user = lp.getUserManager().loadUser(bot.getUUID(), bot.getGameProfile().getName()).join();
            String node = "dimswap.selftest.node";
            user.data().add(net.luckperms.api.node.Node.builder(node).value(false)
                    .withContext(me.badpa.dimswap.perm.GroupContext.KEY, "selftest").build());
            lp.getUserManager().saveUser(user).join();
            try {
                me.badpa.dimswap.perm.GroupContext.changed(bot);
                check("LuckPerms: node unset in the default group", me.badpa.dimswap.perm.Perms.luckPerms(bot, node) == null);
                check("LuckPerms: player context has dimswap:group=default", lp.getContextManager().getContext(bot)
                        .contains(me.badpa.dimswap.perm.GroupContext.KEY, "default"));
                toSelftest.run();
                check("LuckPerms: context follows the group change", lp.getContextManager().getContext(bot)
                        .contains(me.badpa.dimswap.perm.GroupContext.KEY, "selftest"));
                check("LuckPerms: node denied in the selftest group",
                        Boolean.FALSE.equals(me.badpa.dimswap.perm.Perms.luckPerms(bot, node)));
                toDefault.run();
                check("LuckPerms: node unset again back in default", me.badpa.dimswap.perm.Perms.luckPerms(bot, node) == null);
            } finally {
                user.data().clear(n -> n.getKey().equals(node));
                lp.getUserManager().saveUser(user).join();
            }
        }
    }

    /** FTB Ranks types live here so they only load when FTB Ranks is installed. */
    private static final class FtbRanksCheck {
        static void run(ServerPlayer bot, Runnable toSelftest, Runnable toDefault) throws Exception {
            var mgr = dev.ftb.mods.ftbranks.api.FTBRanksAPI.manager();
            String node = "dimswap.selftest.node";
            var rank = mgr.createRank("dimswap_selftest", "DimSwap selftest", 500);
            try {
                var tag = new dev.ftb.mods.ftblibrary.snbt.SNBTCompoundTag();
                tag.putString("type", me.badpa.dimswap.perm.FtbRanksCompat.CONDITION);
                tag.putString("group", "selftest");
                rank.setCondition(mgr.createCondition(rank, tag));
                rank.setPermission(node, dev.ftb.mods.ftbranks.api.PermissionValue.parse("false"));
                rank.add(bot.getGameProfile());
                check("FTB Ranks: condition type registered", me.badpa.dimswap.perm.FtbRanksCompat.CONDITION.equals(rank.getCondition().getType()));
                check("FTB Ranks: rank inactive in the default group", !rank.isActive(bot) && me.badpa.dimswap.perm.Perms.explicit(bot, node) == null);
                toSelftest.run();
                check("FTB Ranks: rank active in the selftest group", rank.isActive(bot));
                check("FTB Ranks: node denied in the selftest group", Boolean.FALSE.equals(me.badpa.dimswap.perm.Perms.explicit(bot, node)));
                toDefault.run();
                check("FTB Ranks: node unset again back in default", me.badpa.dimswap.perm.Perms.explicit(bot, node) == null);
            } finally {
                mgr.deleteRank("dimswap_selftest");
            }
        }
    }

    /** A connection that goes nowhere: every packet is dropped. */
    public static final class DummyConnection extends Connection {
        DummyConnection() { super(PacketFlow.SERVERBOUND); }

        @Override public void send(Packet<?> packet) {}
        @Override public void send(Packet<?> packet, net.minecraft.network.PacketSendListener listener) {}
        @Override public void send(Packet<?> packet, net.minecraft.network.PacketSendListener listener, boolean flush) {}
        @Override public boolean isConnected() { return true; }
        @Override public void flushChannel() {}
        @Override public void tick() {}
        @Override public void disconnect(Component reason) {}
        @Override public void handleDisconnection() {}
        @Override public void setReadOnly() {}
        @Override public SocketAddress getRemoteAddress() { return new InetSocketAddress("127.0.0.1", 0); }
        @Override public String getLoggableAddress(boolean logIPs) { return "selftest"; }
        @Override public <T extends PacketListener> void setupInboundProtocol(
                net.minecraft.network.ProtocolInfo<T> protocol, T listener) {}
        @Override public void setupOutboundProtocol(net.minecraft.network.ProtocolInfo<?> protocol) {}
    }
}
