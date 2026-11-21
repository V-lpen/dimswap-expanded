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

    /** A connection that goes nowhere: every packet is dropped. */
    private static final class DummyConnection extends Connection {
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
