package me.badpa.dimswap.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The in-game config editor. Works on a copy of {@code dimswap.json} as a JSON tree: every form
 * control reads and writes one key of that tree, so keys the forms don't know survive a save.
 * Saving sends the whole tree; the server validates it exactly like {@code /dimswap reload}.
 */
public final class EditorScreen extends Screen {
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int W = 200; // control column width
    private static final int WHITE = 0xFFFFFFFF, GRAY = 0xFFA0A0A0, GOLD = 0xFFFFC94A, RED = 0xFFFF6060, GREEN = 0xFF6CE06C, AQUA = 0xFF6CD6FF;

    @Nullable static EditorScreen current;

    private enum Tab {
        GROUPS("Groups"), SETTINGS("Group settings"), RULES("Gamerules"), ALIASES("Aliases"),
        PLAYERS("Players"), GLOBAL("Global"), RAW("Raw JSON");
        final String title;
        Tab(String title) { this.title = title; }
    }

    private record Flag(String key, boolean def, String label, String tip) {}

    private static final List<Flag> SAVE_FLAGS = List.of(
            new Flag("enderChest", true, "Ender chest", "Each group has its own ender chest contents."),
            new Flag("xp", true, "Experience", "Levels and XP."),
            new Flag("effects", true, "Potion effects", "Active effects."),
            new Flag("food", true, "Hunger", "Food, saturation and exhaustion."),
            new Flag("air", true, "Air", "Remaining air under water."),
            new Flag("fire", true, "Fire", "Burning time."),
            new Flag("health", false, "Health", "Off: health carries over between groups."),
            new Flag("gamemode", true, "Game mode", "Off: the group's default game mode is applied on every visit."),
            new Flag("position", true, "Position", "Where the player last was in the group (used by group aliases)."),
            new Flag("trinkets", true, "Trinkets", "Trinkets slots (Fabric)."),
            new Flag("accessories", true, "Accessories", "Accessories slots."),
            new Flag("curios", true, "Curios", "Curios slots (NeoForge)."),
            new Flag("carryOn", true, "Carry On", "What the player is carrying with Carry On."),
            new Flag("attributes", false, "Attributes", "Attribute base values such as max health."));

    private static final List<String> GAMEMODES = List.of("", "survival", "creative", "adventure", "spectator");
    private static final List<String> DIFFICULTIES = List.of("", "peaceful", "easy", "normal", "hard");
    private static final List<String> TRI = List.of("", "true", "false");

    private JsonObject original;
    private JsonObject working;
    private String hash;
    private final JsonObject meta;
    private JsonArray players;

    private Tab tab = Tab.GROUPS;
    @Nullable private String group;
    private String ruleFilter = "";
    private String status = "";
    private int statusColor = GRAY;
    private boolean saving, ended, leavingForChild, closing;
    private final Map<Tab, Double> scroll = new EnumMap<>(Tab.class);

    private FormList list;
    private MultiLineEditBox raw;
    private String rawText;
    private Button saveButton;

    EditorScreen(JsonObject open) {
        super(Component.literal("DimSwap Editor"));
        original = open.get("config").getAsJsonObject();
        working = original.deepCopy();
        hash = open.get("hash").getAsString();
        meta = open.getAsJsonObject("meta");
        players = open.getAsJsonArray("players");
        List<String> names = groupNames();
        group = names.isEmpty() ? null : names.get(0);
        current = this;
    }

    // ── layout ──────────────────────────────────────────────────────────────

    private int contentTop() {
        return tab == Tab.SETTINGS || tab == Tab.RULES ? 72 : 48;
    }

    @Override
    protected void init() {
        leavingForChild = false;
        Tab[] tabs = Tab.values();
        int total = Math.min(width - 20, 760);
        int tw = (total - (tabs.length - 1) * 2) / tabs.length;
        int x0 = (width - (tw * tabs.length + (tabs.length - 1) * 2)) / 2;
        for (int i = 0; i < tabs.length; i++) {
            Tab t = tabs[i];
            Button b = Button.builder(Component.literal(t.title), btn -> switchTab(t)).bounds(x0 + i * (tw + 2), 22, tw, 20).build();
            b.active = t != tab;
            addRenderableWidget(b);
        }

        int rowWidth = Math.min(width - 40, 560);
        int left = (width - rowWidth) / 2;
        if (tab == Tab.SETTINGS || tab == Tab.RULES) {
            List<String> names = groupNames();
            if (names.isEmpty()) {
                Button none = Button.builder(Component.literal("No groups yet"), b -> {}).bounds(left, 48, W, 20).build();
                none.active = false;
                addRenderableWidget(none);
            } else {
                if (group == null || !names.contains(group)) group = names.get(0);
                addRenderableWidget(CycleButton.<String>builder(Component::literal, group).withValues(names)
                        .create(left, 48, W, 20, Component.literal("Group"), (b, v) -> { group = v; refresh(); }));
            }
            if (tab == Tab.RULES) {
                EditBox filter = new EditBox(font, left + rowWidth - 160, 48, 160, 20, Component.literal("Filter"));
                filter.setHint(Component.literal("Filter rules…"));
                filter.setValue(ruleFilter);
                filter.setResponder(s -> { ruleFilter = s; refresh(); });
                addRenderableWidget(filter);
            }
        }

        int bottom = height - 30;
        if (tab == Tab.RAW) {
            raw = MultiLineEditBox.builder().setX(left).setY(contentTop()).setPlaceholder(Component.literal("{ }"))
                    .build(font, rowWidth, bottom - 4 - contentTop(), Component.literal("Raw JSON"));
            raw.setCharacterLimit(me.badpa.dimswap.editor.EditorWire.MAX_MESSAGE);
            if (rawText == null) rawText = PRETTY.toJson(working);
            raw.setValue(rawText);
            raw.setValueListener(s -> rawText = s);
            addRenderableWidget(raw);
        } else {
            list = new FormList(minecraft, width, bottom - 4 - contentTop(), contentTop(), rowWidth);
            list.setRows(rows());
            list.setScrollAmount(scroll.getOrDefault(tab, 0.0));
            addRenderableWidget(list);
        }

        int bx = width / 2;
        saveButton = addRenderableWidget(Button.builder(Component.literal("Save"), b -> save()).bounds(bx - 154, height - 24, 100, 20)
                .tooltip(Tooltip.create(Component.literal("Check and save dimswap.json on the server (a backup is kept as dimswap.json.bak), then apply it."))).build());
        addRenderableWidget(Button.builder(Component.literal("Revert"), b -> revert()).bounds(bx - 50, height - 24, 100, 20)
                .tooltip(Tooltip.create(Component.literal("Throw away unsaved changes."))).build());
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose()).bounds(bx + 54, height - 24, 100, 20).build());
        saveButton.active = !saving && !ended;
    }

    private void switchTab(Tab t) {
        if (tab == Tab.RAW && !applyRaw()) return;
        if (list != null && tab != Tab.RAW) scroll.put(tab, list.scrollAmount());
        tab = t;
        if (t == Tab.RAW) rawText = PRETTY.toJson(working);
        if (t == Tab.PLAYERS) EditorClient.send(msg("players"));
        rebuildWidgets();
    }

    /** Rebuild the rows of the current tab, keeping the scroll position. */
    private void refresh() {
        if (list == null || tab == Tab.RAW) return;
        double s = list.scrollAmount();
        list.setRows(rows());
        list.setScrollAmount(s);
    }

    private boolean applyRaw() {
        try {
            JsonElement e = JsonParser.parseString(rawText == null ? "" : rawText);
            if (!e.isJsonObject()) throw new IllegalStateException("the top level must be an object { … }");
            working = e.getAsJsonObject();
            return true;
        } catch (Exception ex) {
            setStatus("Raw JSON has an error: " + ex.getMessage(), RED);
            return false;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.centeredText(font, title, width / 2, 8, WHITE);
        boolean dirty = dirty();
        int y = height - 18;
        int x = 8;
        if (dirty) {
            g.text(font, "● Unsaved changes", x, y - 10, GOLD);
        }
        if (!status.isEmpty()) {
            int maxW = width / 2 - 170;
            if (maxW > 40) {
                List<net.minecraft.util.FormattedCharSequence> lines = font.split(Component.literal(status), maxW);
                for (int i = 0; i < Math.min(lines.size(), 2); i++) g.text(font, lines.get(i), x, y + i * 10 - (dirty ? 0 : 4), statusColor);
            } else {
                g.text(font, status, x, 8, statusColor);
            }
        }
    }

    private boolean dirty() {
        if (tab == Tab.RAW && rawText != null) {
            try {
                return !JsonParser.parseString(rawText).equals(original);
            } catch (Exception e) {
                return true;
            }
        }
        return !working.equals(original);
    }

    private void setStatus(String s, int color) {
        status = s;
        statusColor = color;
    }

    // ── server messages ─────────────────────────────────────────────────────

    void onMessage(String t, JsonObject m) {
        switch (t) {
            case "result" -> {
                saving = false;
                if (m.has("ok") && m.get("ok").getAsBoolean()) {
                    original = working.deepCopy();
                    hash = m.get("hash").getAsString();
                    setStatus("Saved and applied.", GREEN);
                } else if (m.has("conflict")) {
                    JsonObject theirs = m.getAsJsonObject("conflict");
                    String theirHash = m.get("conflictHash").getAsString();
                    leavingForChild = true;
                    minecraft.gui.setScreen(new ConfirmScreen(useTheirs -> {
                        if (useTheirs) {
                            original = theirs;
                            working = theirs.deepCopy();
                            rawText = PRETTY.toJson(working);
                            setStatus("Loaded the config as it is now on the server.", AQUA);
                        } else {
                            setStatus("Kept your version. Press Save again to overwrite theirs.", GOLD);
                        }
                        hash = theirHash;
                        minecraft.gui.setScreen(this);
                    }, Component.literal("Someone else changed the config"),
                            Component.literal("dimswap.json changed on the server since you opened the editor. Load the current version (your unsaved edits are lost), or keep yours and overwrite it with the next save?"),
                            Component.literal("Load theirs"), Component.literal("Keep mine")));
                } else {
                    setStatus("Not saved: " + (m.has("error") ? m.get("error").getAsString() : "unknown error"), RED);
                }
                if (saveButton != null) saveButton.active = !ended;
            }
            case "players" -> {
                players = m.getAsJsonArray("players");
                if (tab == Tab.PLAYERS) refresh();
            }
            case "closed" -> {
                ended = true;
                saving = false;
                setStatus(m.has("reason") ? m.get("reason").getAsString() : "The editor session ended.", RED);
                if (saveButton != null) saveButton.active = false;
            }
            default -> { }
        }
    }

    private static JsonObject msg(String t) {
        JsonObject o = new JsonObject();
        o.addProperty("t", t);
        return o;
    }

    private void save() {
        if (saving || ended) return;
        if (tab == Tab.RAW && !applyRaw()) return;
        JsonObject o = msg("save");
        o.addProperty("base", hash);
        o.add("config", working);
        saving = true;
        saveButton.active = false;
        setStatus("Saving…", GRAY);
        try {
            EditorClient.send(o);
        } catch (IllegalArgumentException e) {
            saving = false;
            saveButton.active = true;
            setStatus("Not saved: " + e.getMessage(), RED);
        }
    }

    private void revert() {
        working = original.deepCopy();
        rawText = PRETTY.toJson(working);
        setStatus("Reverted to the saved config.", GRAY);
        rebuildWidgets();
    }

    @Override
    public void onClose() {
        if (dirty() && !closing) {
            leavingForChild = true;
            minecraft.gui.setScreen(new ConfirmScreen(discard -> {
                if (discard) {
                    closing = true;
                    minecraft.gui.setScreen(null);
                } else {
                    minecraft.gui.setScreen(this);
                }
            }, Component.literal("Discard unsaved changes?"), Component.literal("Your edits haven't been saved to the server."),
                    Component.literal("Discard"), Component.literal("Keep editing")));
            return;
        }
        closing = true;
        minecraft.gui.setScreen(null);
    }

    @Override
    public void removed() {
        if (leavingForChild) return;
        if (!ended) EditorClient.send(msg("close"));
        if (current == this) current = null;
    }

    private void openChild(Screen s) {
        leavingForChild = true;
        minecraft.gui.setScreen(s);
    }

    // ── JSON helpers ────────────────────────────────────────────────────────

    private static JsonObject obj(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        if (e == null || !e.isJsonObject()) {
            JsonObject o = new JsonObject();
            parent.add(key, o);
            return o;
        }
        return e.getAsJsonObject();
    }

    @Nullable
    private static JsonObject objOrNull(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static JsonArray arr(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        if (e == null || !e.isJsonArray()) {
            JsonArray a = new JsonArray();
            parent.add(key, a);
            return a;
        }
        return e.getAsJsonArray();
    }

    private static String str(@Nullable JsonObject o, String key) {
        if (o == null) return "";
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static boolean bool(@Nullable JsonObject o, String key, boolean def) {
        if (o == null) return def;
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive()) return def;
        try {
            return e.getAsBoolean();
        } catch (Exception ex) {
            return def;
        }
    }

    /** Set {@code section.<group>} or remove it (null); drops the section when it becomes empty. */
    private void setGroupValue(String section, String g, @Nullable JsonElement v) {
        if (v == null) {
            JsonObject s = objOrNull(working, section);
            if (s != null) s.remove(g);
        } else {
            obj(working, section).add(g, v);
        }
    }

    /** Set a key of {@code section.<group>.<key>} (null removes), dropping empty objects. */
    private void setGroupField(String section, String g, String key, @Nullable JsonElement v) {
        if (v == null) {
            JsonObject s = objOrNull(working, section);
            JsonObject o = s == null ? null : objOrNull(s, g);
            if (o != null) {
                o.remove(key);
                if (o.size() == 0) s.remove(g);
            }
        } else {
            obj(obj(working, section), g).add(key, v);
        }
    }

    private static List<String> stringList(@Nullable JsonElement e) {
        List<String> out = new ArrayList<>();
        if (e != null && e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) if (x.isJsonPrimitive()) out.add(x.getAsString());
        return out;
    }

    private static JsonArray toArray(String commaList) {
        JsonArray a = new JsonArray();
        for (String s : commaList.split(",")) if (!s.isBlank()) a.add(s.trim());
        return a;
    }

    private JsonObject groupsObj() {
        return obj(working, "groups");
    }

    private List<String> groupNames() {
        return new ArrayList<>(groupsObj().keySet());
    }

    private List<String> dimsOf(String g) {
        return stringList(groupsObj().get(g));
    }

    private List<String> knownDims() {
        Set<String> s = new LinkedHashSet<>(stringList(meta.get("dimensions")));
        for (String g : groupNames()) s.addAll(dimsOf(g));
        return new ArrayList<>(s);
    }

    private static boolean validGroupName(String n) {
        return n.matches("[A-Za-z0-9_.\\-]{1,32}") && !Set.of("ReturnContext", "SpawnPoints", "ActiveGroup", "OppedByDimSwap").contains(n);
    }

    // ── row builders ────────────────────────────────────────────────────────

    private List<FormList.Row> rows;

    private List<FormList.Row> rows() {
        rows = new ArrayList<>();
        switch (tab) {
            case GROUPS -> groupsTab();
            case SETTINGS -> settingsTab();
            case RULES -> rulesTab();
            case ALIASES -> aliasesTab();
            case PLAYERS -> playersTab();
            case GLOBAL -> globalTab();
            case RAW -> { }
        }
        return rows;
    }

    private void header(String text) {
        rows.add(new FormList.Row(Component.literal(text), GOLD, true, null, List.of()));
    }

    private void note(String text) {
        for (var line : font.split(Component.literal(text), Math.min(width - 40, 560) - 8)) {
            StringBuilder sb = new StringBuilder();
            line.accept((i, style, cp) -> { sb.appendCodePoint(cp); return true; });
            rows.add(new FormList.Row(Component.literal(sb.toString()), GRAY, false, null, List.of()));
        }
    }

    private void row(String label, int color, @Nullable String tip, AbstractWidget... widgets) {
        rows.add(new FormList.Row(Component.literal(label), color, false, tip == null ? null : Component.literal(tip), List.of(widgets)));
    }

    private Button button(String text, int w, Button.OnPress press) {
        return Button.builder(Component.literal(text), press).size(w, 20).build();
    }

    private CycleButton<String> cycle(List<String> values, String value, Function<String, String> display, Consumer<String> set) {
        List<String> vals = new ArrayList<>(values);
        if (!vals.contains(value)) vals.add(value);
        return CycleButton.<String>builder(v -> Component.literal(display.apply(v)), value).withValues(vals)
                .displayOnlyValue().create(0, 0, W, 20, Component.empty(), (b, v) -> set.accept(v));
    }

    private void choice(String label, @Nullable String tip, List<String> values, String value, Function<String, String> display, Consumer<String> set) {
        row(label, WHITE, tip, cycle(values, value, display, set));
    }

    private void toggle(String label, @Nullable String tip, boolean value, Consumer<Boolean> set) {
        row(label, WHITE, tip, CycleButton.onOffBuilder(value).displayOnlyValue()
                .create(0, 0, W, 20, Component.literal(label), (b, v) -> set.accept(v)));
    }

    /** Three states: unset (shows {@code unsetLabel}), on, off. */
    private void tri(String label, @Nullable String tip, @Nullable Boolean value, String unsetLabel, Consumer<Boolean> set) {
        String cur = value == null ? "" : value.toString();
        choice(label, tip, TRI, cur, v -> v.isEmpty() ? unsetLabel : v.equals("true") ? "On" : "Off",
                v -> set.accept(v.isEmpty() ? null : Boolean.valueOf(v)));
    }

    private EditBox textBox(String value, int w, int max, Consumer<String> set) {
        EditBox b = new EditBox(font, 0, 0, w, 20, Component.empty());
        b.setMaxLength(max);
        b.setValue(value);
        b.setResponder(set);
        return b;
    }

    private void text(String label, @Nullable String tip, String value, Consumer<String> set) {
        row(label, WHITE, tip, textBox(value, W, 512, set));
    }

    /** A number box: empty → {@code set(null)}; invalid input turns red and changes nothing. */
    private EditBox numberBox(String value, int w, boolean decimal, double min, double max, @Nullable String hint, Consumer<JsonPrimitive> set) {
        EditBox b = new EditBox(font, 0, 0, w, 20, Component.empty());
        b.setMaxLength(24);
        b.setValue(value);
        if (hint != null) b.setHint(Component.literal(hint).withStyle(s -> s.withColor(0x707070)));
        b.setResponder(s -> {
            if (s.isBlank()) {
                b.setTextColor(0xFFE0E0E0);
                set.accept(null);
                return;
            }
            try {
                double d = Double.parseDouble(s.trim());
                if (d < min || d > max || (!decimal && d != Math.rint(d))) throw new NumberFormatException();
                b.setTextColor(0xFFE0E0E0);
                set.accept(decimal ? new JsonPrimitive(d) : new JsonPrimitive((long) d));
            } catch (NumberFormatException e) {
                b.setTextColor(RED);
            }
        });
        return b;
    }

    private void number(String label, @Nullable String tip, String value, boolean decimal, double min, double max, @Nullable String hint,
                        Consumer<JsonPrimitive> set) {
        row(label, WHITE, tip, numberBox(value, W, decimal, min, max, hint, set));
    }

    private static String numText(@Nullable JsonObject o, String key) {
        String s = str(o, key);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s;
    }

    // ── Groups ──────────────────────────────────────────────────────────────

    private void groupsTab() {
        note("A player has a separate inventory, ender chest, XP and so on per group. Moving between dimensions of the same group changes nothing; entering another group swaps everything.");
        Map<String, Integer> uses = new HashMap<>();
        for (String g : groupNames()) for (String d : dimsOf(g)) uses.merge(d, 1, Integer::sum);
        Set<String> loaded = new HashSet<>(stringList(meta.get("dimensions")));
        List<String> unassigned = new ArrayList<>(stringList(meta.get("dimensions")));
        uses.keySet().forEach(unassigned::remove);

        for (String g : groupNames()) {
            List<String> dims = dimsOf(g);
            rows.add(new FormList.Row(Component.literal(g + "  (" + dims.size() + (dims.size() == 1 ? " dimension)" : " dimensions)")), AQUA, true, null,
                    List.of(button("Rename", 70, b -> renameGroup(g)), button("Delete", 70, b -> deleteGroup(g)))));
            for (String d : dims) {
                int color = WHITE;
                String tip = null;
                if (uses.getOrDefault(d, 0) > 1) {
                    color = RED;
                    tip = "This dimension is in more than one group; only one of them will apply.";
                } else if (!loaded.contains(d)) {
                    color = GRAY;
                    tip = "Not loaded on the server right now (a typo, or an unloaded world).";
                }
                row("  " + d, color, tip, button("Remove", 70, b -> {
                    JsonArray a = arr(groupsObj(), g);
                    for (int i = 0; i < a.size(); i++) if (a.get(i).getAsString().equals(d)) { a.remove(i); break; }
                    refresh();
                }));
            }
            EditBox add = textBox(unassigned.isEmpty() ? "" : unassigned.get(0), 170, 128, s -> { });
            add.setHint(Component.literal("namespace:path").withStyle(s -> s.withColor(0x707070)));
            Button pick = button("▼", 20, b -> {
                if (unassigned.isEmpty()) return;
                int i = unassigned.indexOf(add.getValue());
                add.setValue(unassigned.get((i + 1) % unassigned.size()));
            });
            pick.setTooltip(Tooltip.create(Component.literal(unassigned.isEmpty() ? "Every loaded dimension is already in a group." : "Cycle through loaded dimensions that are in no group.")));
            row("  Add dimension", GRAY, null, add, pick, button("Add", 50, b -> addDim(g, add.getValue().trim())));
        }
        header("New group");
        EditBox name = textBox("", 170, 32, s -> { });
        name.setHint(Component.literal("name").withStyle(s -> s.withColor(0x707070)));
        row("Name (A-Z a-z 0-9 _ . -)", WHITE, null, name, button("Add group", 74, b -> {
            String n = name.getValue().trim();
            if (!validGroupName(n)) setStatus("'" + n + "' isn't a valid group name.", RED);
            else if (groupsObj().has(n)) setStatus("Group '" + n + "' already exists.", RED);
            else {
                groupsObj().add(n, new JsonArray());
                group = n;
                setStatus("Added group '" + n + "'. Add dimensions to it.", GRAY);
                refresh();
            }
        }));
    }

    private void addDim(String g, String d) {
        if (Identifier.tryParse(d) == null || !d.contains(":")) {
            setStatus("'" + d + "' isn't a dimension id (namespace:path).", RED);
            return;
        }
        String movedFrom = null;
        for (String other : groupNames()) {
            JsonArray a = arr(groupsObj(), other);
            for (int i = 0; i < a.size(); i++) {
                if (a.get(i).getAsString().equals(d)) {
                    if (other.equals(g)) {
                        setStatus(d + " is already in '" + g + "'.", GRAY);
                        return;
                    }
                    a.remove(i);
                    movedFrom = other;
                    break;
                }
            }
        }
        arr(groupsObj(), g).add(d);
        setStatus(movedFrom == null ? "Added " + d + " to '" + g + "'." : "Moved " + d + " from '" + movedFrom + "' to '" + g + "'.", GRAY);
        refresh();
    }

    /** Sections keyed by group name, renamed or removed together with the group. */
    private static final List<String> GROUP_SECTIONS = List.of("groupGameModes", "groupDifficulty", "groupPvp", "groupAccess", "displayNames",
            "groupBorders", "advancementLock", "groupPortals", "groupOverrides", "tabLabels");

    private void renameGroup(String g) {
        openChild(new PromptScreen(this, Component.literal("Rename group '" + g + "'"), g, n -> {
            if (n.equals(g)) return "Type a new name.";
            if (!validGroupName(n)) return "Use A-Z a-z 0-9 _ . - (max 32).";
            if (groupsObj().has(n)) return "A group with that name exists.";
            return null;
        }, n -> {
            renameKey(working, "groups", g, n);
            for (String s : GROUP_SECTIONS) renameKey(working, s, g, n);
            JsonObject gr = objOrNull(working, "groupGameRules");
            if (gr != null) renameKey(gr, "rules", g, n);
            JsonElement ops = working.get("opGroups");
            if (ops != null && ops.isJsonArray()) {
                JsonArray a = ops.getAsJsonArray();
                for (int i = 0; i < a.size(); i++) if (a.get(i).getAsString().equals(g)) a.set(i, new JsonPrimitive(n));
            }
            for (JsonElement al : arr(working, "aliases")) {
                if (al.isJsonObject() && str(al.getAsJsonObject(), "group").equals(g)) al.getAsJsonObject().addProperty("group", n);
            }
            if (g.equals(group)) group = n;
            setStatus("Renamed '" + g + "' to '" + n + "' everywhere in the config. Players' saved inventories for '" + g + "' stay under the old name.", GOLD);
        }));
    }

    /** Rename a key of {@code parent.section} in place, keeping the key order. */
    private static void renameKey(JsonObject parent, String section, String from, String to) {
        JsonObject s = objOrNull(parent, section);
        if (s == null || !s.has(from)) return;
        JsonObject copy = new JsonObject();
        for (var e : s.entrySet()) copy.add(e.getKey().equals(from) ? to : e.getKey(), e.getValue());
        parent.add(section, copy);
    }

    private void deleteGroup(String g) {
        long aliases = 0;
        for (JsonElement al : arr(working, "aliases")) if (al.isJsonObject() && str(al.getAsJsonObject(), "group").equals(g)) aliases++;
        String extra = aliases > 0 ? " " + aliases + " alias(es) go to this group and will stop working." : "";
        long n = aliases;
        openChild(new ConfirmScreen(yes -> {
            if (yes) {
                groupsObj().remove(g);
                for (String s : GROUP_SECTIONS) {
                    JsonObject o = objOrNull(working, s);
                    if (o != null) o.remove(g);
                }
                JsonObject gr = objOrNull(working, "groupGameRules");
                JsonObject rules = gr == null ? null : objOrNull(gr, "rules");
                if (rules != null) rules.remove(g);
                JsonElement ops = working.get("opGroups");
                if (ops != null && ops.isJsonArray()) ops.getAsJsonArray().remove(new JsonPrimitive(g));
                if (g.equals(group)) group = null;
                setStatus("Deleted group '" + g + "'" + (n > 0 ? "; check the Aliases tab." : "."), GOLD);
            }
            minecraft.gui.setScreen(this);
        }, Component.literal("Delete group '" + g + "'?"),
                Component.literal("Its dimensions become ungrouped and its per-group settings are removed. Players' saved inventories for it are kept in their player data." + extra)));
    }

    // ── Group settings ──────────────────────────────────────────────────────

    private void settingsTab() {
        if (group == null) {
            note("Create a group on the Groups tab first.");
            return;
        }
        String g = group;
        header("General");
        text("Display name", "Shown before player names in chat and the tab list. & colour codes work, e.g. &bCreative. Empty: none.",
                str(objOrNull(working, "displayNames"), g), s -> setGroupValue("displayNames", g, s.isEmpty() ? null : new JsonPrimitive(s)));
        text("Tab list label", "Older, plainer label for the tab list. Empty: none.",
                str(objOrNull(working, "tabLabels"), g), s -> setGroupValue("tabLabels", g, s.isEmpty() ? null : new JsonPrimitive(s)));
        choice("Default game mode", "Applied on a first visit, or on every visit when the group doesn't keep game mode.",
                GAMEMODES, str(objOrNull(working, "groupGameModes"), g), v -> v.isEmpty() ? "Unchanged" : cap(v),
                v -> setGroupValue("groupGameModes", g, v.isEmpty() ? null : new JsonPrimitive(v)));
        String serverDiff = str(meta, "serverDifficulty");
        choice("Difficulty", null, DIFFICULTIES, str(objOrNull(working, "groupDifficulty"), g),
                v -> v.isEmpty() ? "Server (" + serverDiff + ")" : cap(v),
                v -> setGroupValue("groupDifficulty", g, v.isEmpty() ? null : new JsonPrimitive(v)));
        tri("PvP", null, optBool(objOrNull(working, "groupPvp"), g), "Server (" + (bool(meta, "serverPvp", true) ? "on" : "off") + ")",
                v -> setGroupValue("groupPvp", g, v == null ? null : new JsonPrimitive(v)));
        tri("Advancement lock", "Locked: players can't earn advancements while in this group.",
                optBool(objOrNull(working, "advancementLock"), g), "Default (locked unless overworld's group)",
                v -> setGroupValue("advancementLock", g, v == null ? null : new JsonPrimitive(v)));
        List<String> ops = stringList(working.get("opGroups"));
        toggle("Op zone", "Players get op while in this group and lose it when they leave (except permanent admins).", ops.contains(g), v -> {
            JsonArray a = arr(working, "opGroups");
            a.remove(new JsonPrimitive(g));
            if (v) a.add(g);
        });

        header("Access");
        JsonObject acc = objOrNull(objOrNull(working, "groupAccess") == null ? new JsonObject() : working.getAsJsonObject("groupAccess"), g);
        toggle("Needs permission", "Entering needs dimswap.access." + g + " (or the op level below).", bool(acc, "permission", false),
                v -> setGroupField("groupAccess", g, "permission", v ? new JsonPrimitive(true) : null));
        number("Op level instead", "Op level that also allows entry when 'Needs permission' is on. Default 2.", numText(acc, "permissionLevel"),
                false, 0, 4, "2", v -> setGroupField("groupAccess", g, "permissionLevel", v));
        number("Max players", "0 or empty: no limit.", numText(acc, "maxPlayers"), false, 0, 100000, "no limit",
                v -> setGroupField("groupAccess", g, "maxPlayers", v));
        text("Whitelist", "Comma-separated player names. If set, only they may enter.", String.join(", ", stringList(acc == null ? null : acc.get("whitelist"))),
                s -> setGroupField("groupAccess", g, "whitelist", toArray(s).isEmpty() ? null : toArray(s)));
        text("Deny message", "Shown when a player can't enter. Empty: the default message.", str(acc, "denyMessage"),
                s -> setGroupField("groupAccess", g, "denyMessage", s.isEmpty() ? null : new JsonPrimitive(s)));

        header("World border");
        JsonObject border = objOrNull(objOrNull(working, "groupBorders") == null ? new JsonObject() : working.getAsJsonObject("groupBorders"), g);
        toggle("Border preset", "Off: the group's dimensions keep whatever border they have.", border != null, v -> {
            if (v) {
                JsonObject b = new JsonObject();
                b.addProperty("size", 1000);
                setGroupValue("groupBorders", g, b);
            } else {
                setGroupValue("groupBorders", g, null);
            }
            refresh();
        });
        if (border != null) {
            number("Size (blocks)", null, numText(border, "size"), true, 1, 5.999997E7, null, v -> { if (v != null) border.add("size", v); });
            number("Center X", null, numText(border, "centerX"), true, -3E7, 3E7, "0", v -> putOrRemove(border, "centerX", v));
            number("Center Z", null, numText(border, "centerZ"), true, -3E7, 3E7, "0", v -> putOrRemove(border, "centerZ", v));
            number("Damage per block", null, numText(border, "damagePerBlock"), true, 0, 1000, "0.2", v -> putOrRemove(border, "damagePerBlock", v));
            number("Warning distance", null, numText(border, "warningBlocks"), false, 0, 100000, "5", v -> putOrRemove(border, "warningBlocks", v));
        }

        header("Portals");
        JsonObject portals = objOrNull(objOrNull(working, "groupPortals") == null ? new JsonObject() : working.getAsJsonObject("groupPortals"), g);
        List<String> dimChoices = new ArrayList<>();
        dimChoices.add("");
        dimChoices.addAll(dimsOf(g));
        choice("Nether portals lead to", "A dimension of this group acting as its nether. Unset: nether portals do nothing outside the default group.",
                dimChoices, str(portals, "nether"), v -> v.isEmpty() ? "Unset" : v,
                v -> setGroupField("groupPortals", g, "nether", v.isEmpty() ? null : new JsonPrimitive(v)));
        choice("End portals lead to", "A dimension of this group acting as its end.", dimChoices, str(portals, "end"), v -> v.isEmpty() ? "Unset" : v,
                v -> setGroupField("groupPortals", g, "end", v.isEmpty() ? null : new JsonPrimitive(v)));
        choice("Overworld (home)", "Where the group's nether and end lead back to, and its fallback spawn. Unset: its first other dimension.",
                dimChoices, str(portals, "overworld"), v -> v.isEmpty() ? "Automatic" : v,
                v -> setGroupField("groupPortals", g, "overworld", v.isEmpty() ? null : new JsonPrimitive(v)));
        number("Nether scale", "Overworld blocks per nether block. Vanilla: 8.", numText(portals, "netherScale"), true, 0.0001, 1E6, "8",
                v -> setGroupField("groupPortals", g, "netherScale", v));

        header("Kept per group (overrides the Global tab)");
        JsonObject over = objOrNull(objOrNull(working, "groupOverrides") == null ? new JsonObject() : working.getAsJsonObject("groupOverrides"), g);
        JsonObject saveSec = objOrNull(working, "save");
        for (Flag f : SAVE_FLAGS) {
            boolean global = bool(saveSec, f.key, f.def);
            tri(f.label, f.tip, optBool(over, f.key), "Global (" + (global ? "on" : "off") + ")",
                    v -> setGroupField("groupOverrides", g, f.key, v == null ? null : new JsonPrimitive(v)));
        }
    }

    private static void putOrRemove(JsonObject o, String key, @Nullable JsonElement v) {
        if (v == null) o.remove(key); else o.add(key, v);
    }

    @Nullable
    private static Boolean optBool(@Nullable JsonObject o, String key) {
        if (o == null || !o.has(key) || !o.get(key).isJsonPrimitive()) return null;
        try {
            return o.get(key).getAsBoolean();
        } catch (Exception e) {
            return null;
        }
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ── Gamerules ───────────────────────────────────────────────────────────

    private void rulesTab() {
        JsonObject gr = obj(working, "groupGameRules");
        toggle("Per-group gamerules", "Off: every group uses the server's gamerules and the overrides below are ignored (they stay in the config).",
                bool(gr, "enabled", true), v -> gr.addProperty("enabled", v));
        if (group == null) {
            note("Create a group on the Groups tab first.");
            return;
        }
        String g = group;
        header("Overrides for '" + g + "' (empty: server value)");
        JsonObject all = objOrNull(meta, "gamerules");
        if (all == null) return;
        JsonObject rules = objOrNull(objOrNull(gr, "rules"), g);
        List<String> names = new ArrayList<>(all.keySet());
        Collections.sort(names);
        String f = ruleFilter.trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (String rule : names) {
            if (!f.isEmpty() && !rule.toLowerCase(Locale.ROOT).contains(f)) continue;
            shown++;
            JsonObject r = all.getAsJsonObject(rule);
            String global = str(r, "global");
            String cur = str(rules, rule);
            Consumer<JsonElement> set = v -> {
                JsonObject rs = obj(obj(gr, "rules"), g);
                if (v == null) {
                    rs.remove(rule);
                    if (rs.size() == 0) obj(gr, "rules").remove(g);
                } else {
                    rs.add(rule, v);
                }
            };
            if (str(r, "type").equals("bool")) {
                choice(rule, "Server value: " + global, TRI, cur, v -> v.isEmpty() ? "Server (" + global + ")" : v,
                        v -> set.accept(v.isEmpty() ? null : new JsonPrimitive(Boolean.valueOf(v))));
            } else {
                number(rule, "Server value: " + global, cur, false, Integer.MIN_VALUE, Integer.MAX_VALUE, "server: " + global, v -> set.accept(v));
            }
        }
        if (shown == 0) note("No gamerule matches '" + ruleFilter + "'.");
    }

    // ── Aliases ─────────────────────────────────────────────────────────────

    private static final List<String> ALIAS_KINDS = List.of("group", "dimension", "clone", "anchor");

    private static String aliasKind(JsonObject a) {
        if (a.has("anchor")) return "anchor";
        if ("clone".equals(str(a, "type"))) return "clone";
        if (a.has("group")) return "group";
        return "dimension";
    }

    private void aliasesTab() {
        note("Each alias is a command of its own, e.g. /creative. Changes apply as soon as you save.");
        JsonArray aliases = arr(working, "aliases");
        for (int i = 0; i < aliases.size(); i++) {
            if (!aliases.get(i).isJsonObject()) continue;
            JsonObject a = aliases.get(i).getAsJsonObject();
            int idx = i;
            rows.add(new FormList.Row(Component.literal("/" + str(a, "name")), AQUA, true, null,
                    List.of(button("Delete", 70, b -> { aliases.remove(idx); refresh(); }))));
            text("Command", "The command name, without /.", str(a, "name"), s -> a.addProperty("name", s.trim()));
            String kind = aliasKind(a);
            choice("Goes to", null, ALIAS_KINDS, kind, v -> switch (v) {
                case "group" -> "A group (where they left it)";
                case "dimension" -> "A dimension";
                case "clone" -> "A fresh copy of a dimension";
                default -> "An anchor";
            }, v -> {
                for (String k : List.of("type", "group", "dimension", "source", "anchor")) a.remove(k);
                List<String> dims = knownDims();
                String firstDim = dims.isEmpty() ? "minecraft:overworld" : dims.get(0);
                switch (v) {
                    case "group" -> a.addProperty("group", groupNames().isEmpty() ? "default" : groupNames().get(0));
                    case "dimension" -> a.addProperty("dimension", firstDim);
                    case "clone" -> { a.addProperty("type", "clone"); a.addProperty("source", firstDim); }
                    default -> a.addProperty("anchor", "");
                }
                refresh();
            });
            switch (kind) {
                case "group" -> choice("Group", null, groupNames(), str(a, "group"), v -> v, v -> a.addProperty("group", v));
                case "dimension" -> choice("Dimension", null, knownDims(), str(a, "dimension"), v -> v, v -> a.addProperty("dimension", v));
                case "clone" -> choice("Copy of", null, knownDims(), str(a, "source"), v -> v, v -> a.addProperty("source", v));
                default -> text("Anchor", "An anchor name (see /dimswap anchor list).", str(a, "anchor"), s -> a.addProperty("anchor", s.trim()));
            }
            choice("Game mode", "Game mode set when the alias is used.", GAMEMODES, str(a, "gamemode"), v -> v.isEmpty() ? "Unchanged" : cap(v),
                    v -> { if (v.isEmpty()) a.remove("gamemode"); else a.addProperty("gamemode", v); });
            number("Op level needed", "0: everyone (unless a permission node says otherwise).", numText(a, "permissionLevel"), false, 0, 4, "0",
                    v -> putOrRemove(a, "permissionLevel", v));
        }
        header("");
        row("New alias", WHITE, null, button("Add alias", 90, b -> {
            JsonObject a = new JsonObject();
            a.addProperty("name", "alias" + (aliases.size() + 1));
            a.addProperty("group", groupNames().isEmpty() ? "default" : groupNames().get(0));
            aliases.add(a);
            refresh();
            list.setScrollAmount(list.maxScrollAmount());
        }));
    }

    // ── Players ─────────────────────────────────────────────────────────────

    private void playersTab() {
        rows.add(new FormList.Row(Component.literal("Online players (" + players.size() + ")"), GOLD, true, null,
                List.of(button("Refresh", 70, b -> EditorClient.send(msg("players"))))));
        for (JsonElement e : players) {
            JsonObject p = e.getAsJsonObject();
            String name = str(p, "name");
            String grp = str(p, "group");
            String where = grp + " · " + str(p, "dimension") + " · " + str(p, "gamemode") + " · " + str(p, "x") + " " + str(p, "y") + " " + str(p, "z");
            row(name + "  " + where, WHITE, where, button("Inventory", 64, b -> runInv(name, grp, false)), button("Ender", 46, b -> runInv(name, grp, true)));
        }
    }

    private void runInv(String player, String grp, boolean ender) {
        if (dirty()) {
            setStatus("Save or revert your changes before opening an inventory.", GOLD);
            return;
        }
        closing = true;
        minecraft.gui.setScreen(null);
        if (minecraft.player != null) minecraft.player.connection.sendCommand("dimswap inv " + player + " " + grp + (ender ? " enderchest" : " inventory"));
    }

    // ── Global ──────────────────────────────────────────────────────────────

    private void globalTab() {
        header("Kept per group (each group has its own)");
        JsonObject save = obj(working, "save");
        for (Flag f : SAVE_FLAGS) toggle(f.label, f.tip, bool(save, f.key, f.def), v -> save.addProperty(f.key, v));
        header("Behaviour");
        globalToggle("chatPrefix", true, "Group name in chat", "Show the group's display name before player names in chat.");
        globalToggle("requireConfirm", true, "Confirm risky commands", "Ask for /dimswap confirm before deleting or resetting.");
        globalToggle("spawnCommand", false, "/spawn and /setspawn", "Register plain /spawn and /setspawn as shortcuts.");
        globalToggle("signs", true, "Sign portals", "Signs with [dimswap] on the first line teleport players.");
        globalToggle("axiomUseInCreative", false, "Axiom in creative", "Non-op players in creative mode get full Axiom, like WorldEdit's use-in-creative.");
        header("Lists (comma-separated)");
        listField("permanentAdmins", "Permanent admins", "Never de-opped by op zones.");
        listField("copyFromBlacklist", "Never clone from", "Dimensions that can't be the source of a clone.");
        listField("copyToBlacklist", "Never clone into", "Dimensions that can't be overwritten by a clone.");
    }

    private void globalToggle(String key, boolean def, String label, String tip) {
        toggle(label, tip, bool(working, key, def), v -> working.addProperty(key, v));
    }

    private void listField(String key, String label, String tip) {
        text(label, tip, String.join(", ", stringList(working.get(key))), s -> working.add(key, toArray(s)));
    }
}
