package me.badpa.dimswap.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;
import me.badpa.dimswap.DimSwap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Custom JSON config at config/dimswap.json. Reloadable via /dimswap reload.
 *
 * Example file:
 * <pre>
 * {
 *   "groups": {
 *     "default":  ["minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"],
 *     "creative": ["dimswap_creative:flat"]
 *   },
 *   "save": {
 *     "enderChest": true, "xp": true, "effects": true, "food": true,
 *     "air": true, "fire": true, "health": false, "gamemode": true,
 *     "position": true, "trinkets": true, "accessories": true, "curios": true
 *   },
 *   "aliases": [
 *     {"name": "creative", "group": "creative", "gamemode": "creative", "permissionLevel": 0},
 *     {"name": "survival", "group": "default",  "gamemode": "survival", "permissionLevel": 0}
 *   ]
 * }
 * </pre>
 */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path configPath() { return me.badpa.dimswap.platform.Platform.get().configDir().resolve("dimswap.json"); }

    private static Map<String, List<ResourceKey<Level>>> groups = new LinkedHashMap<>();
    private static Map<ResourceKey<Level>, String> dimensionToGroup = new HashMap<>();
    private static SaveFlags save = new SaveFlags();
    private static List<Alias> aliases = new ArrayList<>();
    private static Map<String, String> tabLabels = new HashMap<>();
    private static Map<String, Map<String, Boolean>> groupOverrides = new HashMap<>();
    private static Set<ResourceKey<Level>> copyFromBlacklist = new HashSet<>();
    private static Set<ResourceKey<Level>> copyToBlacklist = new HashSet<>();
    // Groups whose dimensions auto-op a player on entry and auto-deop on exit.
    private static Set<String> opGroups = new HashSet<>();
    // Player names (case-insensitive) that DimSwap must never de-op.
    private static Set<String> permanentAdmins = new HashSet<>();
    // Per-group nether/end portal destination overrides (a same-group dimension that
    // acts as that group's nether/end). Absent → a cross-group portal does nothing.
    private static Map<String, Map<PortalKind, ResourceKey<Level>>> groupPortals = new HashMap<>();
    // Per-group gamerule overrides (rule id -> serialized value). Only applied when
    // groupGameRulesEnabled is true; on by default.
    private static boolean groupGameRulesEnabled = true;
    private static Map<String, Map<String, String>> groupGameRules = new HashMap<>();
    // Per-group default gamemode: applied on a first visit (or every visit when
    // that group does not save gamemode). { "<group>": "creative" }
    private static Map<String, String> groupGameModes = new HashMap<>();
    // Per-group difficulty override: { "<group>": "hard" }. Absent → server difficulty.
    private static Map<String, net.minecraft.world.Difficulty> groupDifficulties = new HashMap<>();
    // Embedded web editor settings.
    private static int editorPort = 8087;
    private static String editorBind = "0.0.0.0";
    private static String editorPublicHost = "";
    // Per-group advancement lock: true = players can't earn advancements while in that
    // group. Absent -> locked for every group except the overworld's own group.
    private static Map<String, Boolean> advancementLock = new HashMap<>();
    // Per-group world border presets: { "<group>": {size, centerX, centerZ, ...} }.
    private static Map<String, BorderSettings> groupBorders = new HashMap<>();
    // Bumped on every (re)load so cached per-group GameRules wrappers rebuild.
    private static volatile int generation = 0;

    /** Which vanilla portal a cross-group travel came from, keyed by its target dim. */
    public enum PortalKind { NETHER, END }

    private Config() {}

    /** Load (or create with defaults) the config file. */
    public static synchronized void load() {
        try {
            if (!Files.exists(configPath())) {
                writeDefaults();
            }
            String text = Files.readString(configPath());
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            parse(root);
            loadedOnce = true;
            DimSwap.LOGGER.info("DimSwap config loaded: {} groups, {} aliases", groups.size(), aliases.size());
        } catch (Exception e) {
            if (loadedOnce) {
                // A typo in a reload must not throw every player's groups back to "default".
                DimSwap.LOGGER.error("Failed to reload DimSwap config — keeping the previous settings", e);
            } else {
                DimSwap.LOGGER.error("Failed to load DimSwap config — using defaults", e);
                applyDefaults();
            }
        }
    }

    private static boolean loadedOnce = false;

    /** Like {@link #load()} but throws (leaving the previous settings in place) when the file is invalid. */
    private static synchronized void loadStrict() throws Exception {
        JsonObject root = JsonParser.parseString(Files.readString(configPath())).getAsJsonObject();
        parse(root);
        loadedOnce = true;
    }

    /** Names that would collide with the keys DimSwap stores next to group snapshots in player data. */
    private static final Set<String> RESERVED_GROUPS = Set.of("ReturnContext", "SpawnPoints", "ActiveGroup", "OppedByDimSwap");

    /** True if {@code name} can be used as a group name. */
    public static boolean validGroupName(String name) {
        return name != null && name.matches("[A-Za-z0-9_.\\-]{1,32}") && !RESERVED_GROUPS.contains(name);
    }

    private static void writeDefaults() throws IOException {
        Files.createDirectories(configPath().getParent());
        String defaults = """
                {
                  "groups": {
                    "default":  ["minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"]
                  },
                  "save": {
                    "enderChest": true,
                    "xp": true,
                    "effects": true,
                    "food": true,
                    "air": true,
                    "fire": true,
                    "health": false,
                    "gamemode": true,
                    "position": true,
                    "trinkets": true,
                    "accessories": true,
                    "curios": true,
                    "carryOn": true,
                    "attributes": false
                  },
                  "aliases": [],
                  "copyFromBlacklist": [],
                  "copyToBlacklist": [],
                  "opGroups": [],
                  "permanentAdmins": [],
                  "groupPortals": {},
                  "groupGameRules": {
                    "enabled": true,
                    "rules": {}
                  },
                  "groupDifficulty": {},
                  "advancementLock": {},
                  "groupBorders": {},
                  "groupPvp": {},
                  "groupAccess": {},
                  "displayNames": {},
                  "chatPrefix": true,
                  "requireConfirm": true,
                  "spawnCommand": false,
                  "signs": true,
                  "editor": {
                    "port": 8087,
                    "bindAddress": "0.0.0.0",
                    "publicHost": ""
                  }
                }
                """;
        Files.writeString(configPath(), defaults);
    }

    private static void parse(JsonObject root) {
        Object[] prev = {groups, dimensionToGroup, save, aliases, tabLabels, groupOverrides, copyFromBlacklist,
                copyToBlacklist, opGroups, permanentAdmins, groupPortals, groupGameRulesEnabled, groupGameRules,
                groupGameModes, groupDifficulties, advancementLock, groupBorders, editorPort, editorBind, editorPublicHost};
        try {
            parse0(root);
        } catch (RuntimeException e) {
            groups = cast(prev[0]); dimensionToGroup = cast(prev[1]); save = (SaveFlags) prev[2]; aliases = cast(prev[3]);
            tabLabels = cast(prev[4]); groupOverrides = cast(prev[5]); copyFromBlacklist = cast(prev[6]);
            copyToBlacklist = cast(prev[7]); opGroups = cast(prev[8]); permanentAdmins = cast(prev[9]);
            groupPortals = cast(prev[10]); groupGameRulesEnabled = (Boolean) prev[11]; groupGameRules = cast(prev[12]);
            groupGameModes = cast(prev[13]); groupDifficulties = cast(prev[14]); advancementLock = cast(prev[15]);
            groupBorders = cast(prev[16]); editorPort = (Integer) prev[17]; editorBind = (String) prev[18];
            editorPublicHost = (String) prev[19];
            throw e;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T cast(Object o) { return (T) o; }

    private static void parse0(JsonObject root) {
        Map<String, List<ResourceKey<Level>>> newGroups = new LinkedHashMap<>();
        Map<ResourceKey<Level>, String> newDimToGroup = new HashMap<>();

        if (root.has("groups") && root.get("groups").isJsonObject()) {
            JsonObject groupsObj = root.getAsJsonObject("groups");
            for (var entry : groupsObj.entrySet()) {
                String groupName = entry.getKey();
                if (!validGroupName(groupName)) {
                    DimSwap.LOGGER.warn("DimSwap: group name '{}' is invalid or reserved (use A-Z a-z 0-9 _ . -, max 32) — skipped", groupName);
                    continue;
                }
                List<ResourceKey<Level>> dims = new ArrayList<>();
                if (entry.getValue().isJsonArray()) {
                    for (var dimElem : entry.getValue().getAsJsonArray()) {
                        ResourceLocation rl = ResourceLocation.tryParse(dimElem.getAsString());
                        if (rl != null) {
                            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, rl);
                            dims.add(key);
                            newDimToGroup.put(key, groupName);
                        }
                    }
                }
                newGroups.put(groupName, dims);
            }
        }
        groups = newGroups;
        dimensionToGroup = newDimToGroup;

        SaveFlags newSave = new SaveFlags();
        if (root.has("save") && root.get("save").isJsonObject()) {
            JsonObject s = root.getAsJsonObject("save");
            newSave.enderChest = asBool(s, "enderChest", true);
            newSave.xp         = asBool(s, "xp", true);
            newSave.effects    = asBool(s, "effects", true);
            newSave.food       = asBool(s, "food", true);
            newSave.air        = asBool(s, "air", true);
            newSave.fire       = asBool(s, "fire", true);
            newSave.health     = asBool(s, "health", false);
            newSave.gamemode   = asBool(s, "gamemode", true);
            newSave.position   = asBool(s, "position", true);
            newSave.trinkets   = asBool(s, "trinkets", true);
            newSave.accessories = asBool(s, "accessories", true);
            newSave.curios     = asBool(s, "curios", true);
            newSave.carryOn    = asBool(s, "carryOn", true);
            newSave.attributes = asBool(s, "attributes", false);
        }
        save = newSave;

        List<Alias> newAliases = new ArrayList<>();
        if (root.has("aliases") && root.get("aliases").isJsonArray()) {
            for (var elem : root.getAsJsonArray("aliases")) {
                if (!elem.isJsonObject()) continue;
                JsonObject a = elem.getAsJsonObject();
                String name = a.has("name") ? a.get("name").getAsString() : null;
                String type = a.has("type") ? a.get("type").getAsString() : "go";
                // "go" aliases target a "group" (preferred) or a fixed "dimension";
                // "clone" aliases use "source".
                if (a.has("anchor") && name != null) {
                    newAliases.add(new Alias(name, "anchor", Level.OVERWORLD,
                            a.has("gamemode") ? a.get("gamemode").getAsString() : null,
                            a.has("permissionLevel") ? a.get("permissionLevel").getAsInt() : 0,
                            null, a.get("anchor").getAsString().toLowerCase(Locale.ROOT)));
                    continue;
                }
                String group = "go".equals(type) && a.has("group") ? a.get("group").getAsString() : null;
                if (group != null) {
                    ResourceKey<Level> first = newGroups.getOrDefault(group, List.of()).stream().findFirst().orElse(null);
                    if (name == null || first == null) {
                        DimSwap.LOGGER.warn("DimSwap: alias '{}' targets group '{}', which has no dimensions — skipped", name, group);
                        continue;
                    }
                    String gm0 = a.has("gamemode") ? a.get("gamemode").getAsString() : null;
                    int perm0 = a.has("permissionLevel") ? a.get("permissionLevel").getAsInt() : 0;
                    newAliases.add(new Alias(name, type, first, gm0, perm0, group, null));
                    continue;
                }
                String dim = a.has("dimension") ? a.get("dimension").getAsString()
                        : (a.has("source") ? a.get("source").getAsString() : null);
                String gm = a.has("gamemode") ? a.get("gamemode").getAsString() : null;
                int permLevel = a.has("permissionLevel") ? a.get("permissionLevel").getAsInt() : 0;
                if (name == null || dim == null) continue;
                ResourceLocation rl = ResourceLocation.tryParse(dim);
                if (rl == null) continue;
                newAliases.add(new Alias(name, type, ResourceKey.create(Registries.DIMENSION, rl), gm, permLevel, null, null));
            }
        }
        aliases = newAliases;

        Map<String, String> newLabels = new HashMap<>();
        if (root.has("tabLabels") && root.get("tabLabels").isJsonObject()) {
            JsonObject obj = root.getAsJsonObject("tabLabels");
            for (var entry : obj.entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    newLabels.put(entry.getKey(), entry.getValue().getAsString());
                }
            }
        }
        tabLabels = newLabels;

        Map<String, Map<String, Boolean>> newOverrides = new HashMap<>();
        if (root.has("groupOverrides") && root.get("groupOverrides").isJsonObject()) {
            JsonObject all = root.getAsJsonObject("groupOverrides");
            for (var groupEntry : all.entrySet()) {
                if (!groupEntry.getValue().isJsonObject()) continue;
                Map<String, Boolean> flags = new HashMap<>();
                for (var flagEntry : groupEntry.getValue().getAsJsonObject().entrySet()) {
                    if (flagEntry.getValue().isJsonPrimitive()) {
                        flags.put(flagEntry.getKey(), flagEntry.getValue().getAsBoolean());
                    }
                }
                newOverrides.put(groupEntry.getKey(), flags);
            }
        }
        groupOverrides = newOverrides;

        // Dimensions that may never be used as a clone source / clone target.
        copyFromBlacklist = parseDimSet(root, "copyFromBlacklist");
        copyToBlacklist = parseDimSet(root, "copyToBlacklist");

        // Auto-op zone: whole groups whose members grant op on entry, deop on exit.
        opGroups = parseStringSet(root, "opGroups", false);
        // Permanent admins: never auto-deopped (matched case-insensitively).
        permanentAdmins = parseStringSet(root, "permanentAdmins", true);

        // Per-group nether/end portal remaps.
        groupPortals = parseGroupPortals(root);

        // Per-group gamerules: { "enabled": bool, "rules": { "<group>": { "<rule>": value } } }
        boolean grEnabled = true;
        Map<String, Map<String, String>> grRules = new HashMap<>();
        if (root.has("groupGameRules") && root.get("groupGameRules").isJsonObject()) {
            JsonObject gr = root.getAsJsonObject("groupGameRules");
            grEnabled = asBool(gr, "enabled", true);
            if (gr.has("rules") && gr.get("rules").isJsonObject()) {
                for (var g : gr.getAsJsonObject("rules").entrySet()) {
                    if (!g.getValue().isJsonObject()) continue;
                    Map<String, String> m = new LinkedHashMap<>();
                    for (var r : g.getValue().getAsJsonObject().entrySet()) {
                        if (r.getValue().isJsonPrimitive()) m.put(r.getKey(), r.getValue().getAsString());
                    }
                    if (!m.isEmpty()) grRules.put(g.getKey(), m);
                }
            }
        }
        groupGameRulesEnabled = grEnabled;
        groupGameRules = grRules;
        Map<String, String> gms = new HashMap<>();
        if (root.has("groupGameModes") && root.get("groupGameModes").isJsonObject()) {
            for (var e : root.getAsJsonObject("groupGameModes").entrySet()) {
                if (e.getValue().isJsonPrimitive()) gms.put(e.getKey(), e.getValue().getAsString());
            }
        }
        groupGameModes = gms;
        Map<String, net.minecraft.world.Difficulty> diffs = new HashMap<>();
        if (root.has("groupDifficulty") && root.get("groupDifficulty").isJsonObject()) {
            for (var e : root.getAsJsonObject("groupDifficulty").entrySet()) {
                if (!e.getValue().isJsonPrimitive()) continue;
                net.minecraft.world.Difficulty d = net.minecraft.world.Difficulty.byName(e.getValue().getAsString().toLowerCase(Locale.ROOT));
                if (d != null) diffs.put(e.getKey(), d);
                else DimSwap.LOGGER.warn("DimSwap: unknown difficulty '{}' for group '{}'", e.getValue().getAsString(), e.getKey());
            }
        }
        groupDifficulties = diffs;
        Map<String, Boolean> locks = new HashMap<>();
        if (root.has("advancementLock") && root.get("advancementLock").isJsonObject()) {
            for (var e : root.getAsJsonObject("advancementLock").entrySet()) {
                if (e.getValue().isJsonPrimitive()) locks.put(e.getKey(), e.getValue().getAsBoolean());
            }
        }
        advancementLock = locks;
        Map<String, BorderSettings> borders = new HashMap<>();
        if (root.has("groupBorders") && root.get("groupBorders").isJsonObject()) {
            for (var e : root.getAsJsonObject("groupBorders").entrySet()) {
                if (!e.getValue().isJsonObject()) continue;
                JsonObject b = e.getValue().getAsJsonObject();
                if (!b.has("size")) continue;
                borders.put(e.getKey(), new BorderSettings(
                        Math.max(1.0, Math.min(5.999997E7, b.get("size").getAsDouble())),
                        b.has("centerX") ? b.get("centerX").getAsDouble() : 0.0,
                        b.has("centerZ") ? b.get("centerZ").getAsDouble() : 0.0,
                        b.has("damagePerBlock") ? b.get("damagePerBlock").getAsDouble() : 0.2,
                        b.has("warningBlocks") ? b.get("warningBlocks").getAsInt() : 5));
            }
        }
        groupBorders = borders;
        int port = 8087; String bind = "0.0.0.0"; String host = "";
        if (root.has("editor") && root.get("editor").isJsonObject()) {
            JsonObject ed = root.getAsJsonObject("editor");
            if (ed.has("port")) port = ed.get("port").getAsInt();
            if (ed.has("bindAddress")) bind = ed.get("bindAddress").getAsString();
            if (ed.has("publicHost")) host = ed.get("publicHost").getAsString();
        }
        GroupExtras extras = GroupExtras.parse(root);
        editorPort = port; editorBind = bind; editorPublicHost = host;
        GroupExtras.set(extras);
        generation++;
    }

    /** Parse {@code groupPortals: { "<group>": { "nether": "ns:dim", "end": "ns:dim" } }}. */
    private static Map<String, Map<PortalKind, ResourceKey<Level>>> parseGroupPortals(JsonObject root) {
        Map<String, Map<PortalKind, ResourceKey<Level>>> out = new HashMap<>();
        if (root.has("groupPortals") && root.get("groupPortals").isJsonObject()) {
            for (var entry : root.getAsJsonObject("groupPortals").entrySet()) {
                if (!entry.getValue().isJsonObject()) continue;
                JsonObject o = entry.getValue().getAsJsonObject();
                Map<PortalKind, ResourceKey<Level>> m = new EnumMap<>(PortalKind.class);
                putPortalDim(o, "nether", PortalKind.NETHER, m);
                putPortalDim(o, "end", PortalKind.END, m);
                if (!m.isEmpty()) out.put(entry.getKey(), m);
            }
        }
        return out;
    }

    private static void putPortalDim(JsonObject o, String key, PortalKind kind,
                                     Map<PortalKind, ResourceKey<Level>> into) {
        if (o.has(key) && o.get(key).isJsonPrimitive()) {
            ResourceLocation rl = ResourceLocation.tryParse(o.get(key).getAsString());
            if (rl != null) into.put(kind, ResourceKey.create(Registries.DIMENSION, rl));
        }
    }

    /** Parse a JSON string array into a set, optionally lower-casing each entry. */
    private static Set<String> parseStringSet(JsonObject root, String key, boolean lowerCase) {
        Set<String> set = new HashSet<>();
        if (root.has(key) && root.get(key).isJsonArray()) {
            for (var elem : root.getAsJsonArray(key)) {
                if (!elem.isJsonPrimitive()) continue;
                String s = elem.getAsString();
                if (s.isBlank()) continue;
                set.add(lowerCase ? s.toLowerCase(Locale.ROOT) : s);
            }
        }
        return set;
    }

    /** Parse a JSON array of dimension IDs into a set of dimension keys. */
    private static Set<ResourceKey<Level>> parseDimSet(JsonObject root, String key) {
        Set<ResourceKey<Level>> set = new HashSet<>();
        if (root.has(key) && root.get(key).isJsonArray()) {
            for (var elem : root.getAsJsonArray(key)) {
                if (!elem.isJsonPrimitive()) continue;
                ResourceLocation rl = ResourceLocation.tryParse(elem.getAsString());
                if (rl != null) set.add(ResourceKey.create(Registries.DIMENSION, rl));
            }
        }
        return set;
    }

    private static boolean asBool(JsonObject o, String k, boolean d) {
        return o.has(k) ? o.get(k).getAsBoolean() : d;
    }

    private static void applyDefaults() {
        groups = new LinkedHashMap<>();
        groups.put("default", List.of(
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:overworld")),
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:the_nether")),
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("minecraft:the_end"))
        ));
        dimensionToGroup = new HashMap<>();
        for (ResourceKey<Level> k : groups.get("default")) dimensionToGroup.put(k, "default");
        save = new SaveFlags();
        aliases = new ArrayList<>();
        groupPortals = new HashMap<>();
    }

    /** Returns the group name a dimension belongs to (or "default" if unassigned). */
    public static String groupForDim(ResourceKey<Level> dim) {
        return dimensionToGroup.getOrDefault(dim, "default");
    }

    /** The first dimension listed for a group, or null if the group is empty/unknown. */
    @org.jetbrains.annotations.Nullable
    public static ResourceKey<Level> firstDimOf(String group) {
        List<ResourceKey<Level>> dims = groups.get(group);
        return (dims == null || dims.isEmpty()) ? null : dims.get(0);
    }

    /** True if a dimension is blacklisted from being cloned FROM (as a clone source). */
    public static boolean isCopyFromBlacklisted(ResourceKey<Level> dim) {
        return copyFromBlacklist.contains(dim);
    }

    /** True if a dimension is blacklisted from being cloned TO (as a clone target). */
    public static boolean isCopyToBlacklisted(ResourceKey<Level> dim) {
        return copyToBlacklist.contains(dim);
    }

    /** True if entering this group's dimensions should auto-op the player. */
    public static boolean isOpGroup(String group) {
        return opGroups.contains(group);
    }

    /** True if this player name is a permanent admin (never auto-deopped). */
    public static boolean isPermanentAdmin(String playerName) {
        return playerName != null && permanentAdmins.contains(playerName.toLowerCase(Locale.ROOT));
    }

    /** True if any auto-op group is configured (cheap gate to skip op logic entirely). */
    public static boolean hasOpGroups() {
        return !opGroups.isEmpty();
    }

    /**
     * The same-group dimension configured to act as {@code group}'s nether/end, or
     * {@code null} if none is set (in which case a cross-group portal of that kind is
     * simply blocked).
     */
    @org.jetbrains.annotations.Nullable
    public static ResourceKey<Level> portalDest(String group, PortalKind kind) {
        Map<PortalKind, ResourceKey<Level>> m = groupPortals.get(group);
        return m == null ? null : m.get(kind);
    }

    public static SaveFlags save() { return save; }

    public static boolean groupGameRulesEnabled() { return groupGameRulesEnabled; }
    public static int generation() { return generation; }

    /** Gamerule overrides for a group (rule id -> value); empty if none. */
    public static Map<String, String> gameRuleOverrides(String group) {
        return groupGameRules.getOrDefault(group, Map.of());
    }

    /** Group border preset: size in blocks, centre, and damage settings. */
    public record BorderSettings(double size, double centerX, double centerZ, double damagePerBlock, int warningBlocks) {}

    @org.jetbrains.annotations.Nullable
    public static BorderSettings groupBorder(String group) { return groupBorders.get(group); }
    public static Map<String, BorderSettings> groupBorders() { return Collections.unmodifiableMap(groupBorders); }

    /**
     * True if players can't earn advancements while in {@code group}. Unless set explicitly,
     * every group except the overworld's own group is locked, so creative-style groups can't
     * feed progress into survival.
     */
    public static boolean advancementsLocked(String group) {
        Boolean explicit = advancementLock.get(group);
        if (explicit != null) return explicit;
        return !group.equals(groupForDim(Level.OVERWORLD));
    }

    /** Set (non-null) or clear (null) a group's advancement lock. */
    public static void setAdvancementLock(String group, @org.jetbrains.annotations.Nullable Boolean locked) throws IOException {
        editFile(root -> {
            JsonObject g = child(root, "advancementLock");
            if (locked == null) g.remove(group); else g.addProperty(group, locked);
        });
    }

    /** Set (non-null) or clear (null) a group's world border size. */
    public static void setGroupBorderSize(String group, @org.jetbrains.annotations.Nullable Double size) throws IOException {
        editFile(root -> {
            JsonObject g = child(root, "groupBorders");
            if (size == null) { g.remove(group); return; }
            JsonObject b = g.has(group) && g.get(group).isJsonObject() ? g.getAsJsonObject(group) : new JsonObject();
            b.addProperty("size", size);
            g.add(group, b);
        });
    }

    // ── Programmatic edits (commands) ────────────────────────────────────────

    /** Read the config file, let {@code edit} mutate it, write it back and reload. */
    public static synchronized void editFile(java.util.function.Consumer<JsonObject> edit) throws IOException {
        if (!Files.exists(configPath())) writeDefaults();
        JsonObject root = JsonParser.parseString(Files.readString(configPath())).getAsJsonObject();
        edit.accept(root);
        Files.writeString(configPath(), GSON.toJson(root));
        load();
    }

    /** Get or create the object {@code parent.key}. */
    public static JsonObject child(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonObject()) parent.add(key, new JsonObject());
        return parent.getAsJsonObject(key);
    }

    /** Put {@code dim} into {@code group} (removing it from any other group first). */
    public static void assignDimToGroup(ResourceKey<Level> dim, String group) throws IOException {
        String id = dim.location().toString();
        editFile(root -> {
            JsonObject groupsObj = child(root, "groups");
            for (var e : groupsObj.entrySet()) {
                if (e.getValue().isJsonArray()) e.getValue().getAsJsonArray().remove(new JsonPrimitive(id));
            }
            if (!groupsObj.has(group) || !groupsObj.get(group).isJsonArray()) groupsObj.add(group, new JsonArray());
            groupsObj.getAsJsonArray(group).add(id);
        });
    }

    /** Remove {@code dim} from every group. */
    public static void unassignDim(ResourceKey<Level> dim) throws IOException {
        String id = dim.location().toString();
        editFile(root -> {
            JsonObject groupsObj = child(root, "groups");
            for (var e : groupsObj.entrySet()) {
                if (e.getValue().isJsonArray()) e.getValue().getAsJsonArray().remove(new JsonPrimitive(id));
            }
        });
    }

    /** Set (value != null) or clear (value == null) a group gamerule override. */
    public static void setGroupGameRule(String group, String rule, @org.jetbrains.annotations.Nullable String value) throws IOException {
        editFile(root -> {
            JsonObject g = child(child(child(root, "groupGameRules"), "rules"), group);
            if (value == null) g.remove(rule); else g.addProperty(rule, value);
        });
    }

    /** Group difficulty override, or null to use the server's difficulty. */
    @org.jetbrains.annotations.Nullable
    public static net.minecraft.world.Difficulty groupDifficulty(String group) { return groupDifficulties.get(group); }
    public static boolean hasGroupDifficulties() { return !groupDifficulties.isEmpty(); }

    /** Set (non-null) or clear (null) a group's difficulty. */
    public static void setGroupDifficulty(String group, @org.jetbrains.annotations.Nullable String difficulty) throws IOException {
        editFile(root -> {
            JsonObject g = child(root, "groupDifficulty");
            if (difficulty == null) g.remove(group); else g.addProperty(group, difficulty);
        });
    }

    public static int editorPort() { return editorPort; }
    public static String editorBind() { return editorBind; }
    public static String editorPublicHost() { return editorPublicHost; }
    public static Path path() { return configPath(); }

    /** Raw config file text (creating defaults if missing). */
    public static synchronized String readRaw() throws IOException {
        if (!Files.exists(configPath())) writeDefaults();
        return Files.readString(configPath());
    }

    /**
     * Validate and write a whole new config (pretty-printed), keeping a .bak of the
     * previous file. Throws IllegalArgumentException on invalid input. Caller reloads.
     */
    public static synchronized void writeRaw(String json) throws IOException {
        JsonObject root;
        try {
            root = JsonParser.parseString(json).getAsJsonObject();
        } catch (Exception e) {
            throw new IllegalArgumentException("Not a JSON object: " + e.getMessage());
        }
        if (root.has("groups") && !root.get("groups").isJsonObject())
            throw new IllegalArgumentException("'groups' must be an object");
        if (Files.exists(configPath())) {
            Files.copy(configPath(), configPath().resolveSibling("dimswap.json.bak"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        String previous = Files.exists(configPath()) ? Files.readString(configPath()) : null;
        Files.writeString(configPath(), GSON.toJson(root));
        try {
            loadStrict();
        } catch (Exception e) {
            if (previous != null) Files.writeString(configPath(), previous);
            throw new IllegalArgumentException("Invalid config, nothing was saved: " + e);
        }
    }

    public static String groupGameMode(String group) { return groupGameModes.get(group); }

    /** Set (non-null) or clear (null) a group's default gamemode. */
    public static void setGroupGameMode(String group, @org.jetbrains.annotations.Nullable String mode) throws IOException {
        editFile(root -> {
            JsonObject g = child(root, "groupGameModes");
            if (mode == null) g.remove(group); else g.addProperty(group, mode);
        });
    }

    /** Remove a top-level key's group entry, or set it to {@code value} (any JSON). */
    public static void setGroupValue(String section, String group, @org.jetbrains.annotations.Nullable com.google.gson.JsonElement value) throws IOException {
        editFile(root -> {
            JsonObject g = child(root, section);
            if (value == null) g.remove(group); else g.add(group, value);
        });
    }

    public static void setGroupGameRulesEnabled(boolean enabled) throws IOException {
        editFile(root -> child(root, "groupGameRules").addProperty("enabled", enabled));
    }
    public static List<Alias> aliases() { return Collections.unmodifiableList(aliases); }
    public static Map<String, List<ResourceKey<Level>>> groups() { return Collections.unmodifiableMap(groups); }

    /** Returns the tab-list label for a group, or null if none configured (caller decides fallback). */
    public static String tabLabel(String group) { return tabLabels.get(group); }

    /**
     * Returns the effective save-flag for a group: per-group override if set,
     * otherwise the global default. Used by capture/apply to know which fields
     * to persist for which group.
     */
    public static SaveFlags saveForGroup(String group) {
        Map<String, Boolean> overrides = groupOverrides.get(group);
        if (overrides == null || overrides.isEmpty()) return save;
        SaveFlags merged = new SaveFlags();
        merged.enderChest = overrides.getOrDefault("enderChest", save.enderChest);
        merged.xp         = overrides.getOrDefault("xp",         save.xp);
        merged.effects    = overrides.getOrDefault("effects",    save.effects);
        merged.food       = overrides.getOrDefault("food",       save.food);
        merged.air        = overrides.getOrDefault("air",        save.air);
        merged.fire       = overrides.getOrDefault("fire",       save.fire);
        merged.health     = overrides.getOrDefault("health",     save.health);
        merged.gamemode   = overrides.getOrDefault("gamemode",   save.gamemode);
        merged.position   = overrides.getOrDefault("position",   save.position);
        merged.trinkets   = overrides.getOrDefault("trinkets",   save.trinkets);
        merged.accessories = overrides.getOrDefault("accessories", save.accessories);
        merged.curios     = overrides.getOrDefault("curios",     save.curios);
        merged.carryOn    = overrides.getOrDefault("carryOn",    save.carryOn);
        merged.attributes = overrides.getOrDefault("attributes", save.attributes);
        return merged;
    }

    public static final class SaveFlags {
        public boolean enderChest = true;
        public boolean xp = true;
        public boolean effects = true;
        public boolean food = true;
        public boolean air = true;
        public boolean fire = true;
        public boolean health = false;
        public boolean gamemode = true;
        public boolean position = true;
        public boolean trinkets = true;
        public boolean accessories = true;
        public boolean curios = true;
        public boolean carryOn = true;
        /** Max health and every other attribute's base value + permanent modifiers. */
        public boolean attributes = false;
    }

    /**
     * @param type "go" for teleport-and-swap-state aliases (uses {@code dimension} + {@code gamemode}),
     *             or "clone" for clone-from aliases (uses {@code dimension} as the source).
     * @param group for a group "go" alias, the target group (then {@code dimension} is just
     *              its first dimension); null for a fixed-dimension alias.
     */
    public record Alias(String name, String type, ResourceKey<Level> dimension, String gamemode, int permissionLevel,
                        @org.jetbrains.annotations.Nullable String group,
                        @org.jetbrains.annotations.Nullable String anchor) {}
}
