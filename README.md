# DimSwap

**Per-dimension-group player state isolation for Fabric and NeoForge.**
Based on [DimSwap](https://github.com/ItzAmirreza/DimSwap) by Amirreza (MIT), extended with runtime world creation and per-group gamerules, time and weather. One repository, one shared code base: `common/` holds the mod, `fabric/` and `neoforge/` only hold the loader glue.
Save and restore inventory, ender chest, XP, potion effects, hunger, gamemode, position, and Trinkets / Accessories (Fabric) or Curios (NeoForge) slots automatically when a player crosses between configurable dimension groups.

> **Sinytra Connector?** The Fabric jar declares itself incompatible with Connector on purpose; use the NeoForge jar there.

Build a **creative test world that can't leak into survival** — or a hardcore zone with its own progression, or a minigame dimension with its own loadout — entirely server-side, no client mods required, no datapack hacks.

---

## Why this exists

Running a creative build world next to survival usually means a second server process, or accepting that creative items will leak into the survival world. DimSwap keeps them apart on one server.

DimSwap saves the player's full state right before a cross-group dimension change (at the start of `ServerPlayer#changeDimension`) and restores the destination group's state right after (Fabric's `AFTER_PLAYER_CHANGE_WORLD`). First-time visits get a clean wipe so nothing carries over.

## Features

- **Vanilla state**: main inventory + armor + offhand, ender chest, XP levels, active potion effects, food, air supply, fire ticks, gamemode, position
- **Trinkets / Accessories slots** (optional deps): every accessory slot (and Accessories cosmetic slots) saved and restored per group
- **Create worlds by command** — `/dimswap world create <name> <group> [flat|normal]` makes a new dimension instantly, no datapack, and puts it in a group
- **Per-group gamerules** (opt-in) — e.g. `keepInventory` on only in Creative, `doMobSpawning` off only in a build world
- **Carry On** (optional dep): the block/entity a player is holding is group-scoped too, so you can't carry a chest of loot from Survival into Creative and back to duplicate it
- **Advancement lock** — nothing can be earned while a player is in a non-overworld group (on by default), so a creative world cannot feed progress or recipes into survival
- **Per-group world border** — each group has its own border, shared by its dimensions, with an optional preset
- **LuckPerms** (optional) — every command has a `dimswap.*` node; unset nodes fall back to the normal op levels
- **Configurable**: which fields to swap, how dimensions are grouped, what commands to expose
- **Atomic & defensive**: failed save/restore wipes state defensively to prevent leaks; per-player NBT keeps snapshots scoped
- **Custom aliases**: define `/creative` and `/survival` (or any name) as one-shot teleport-and-swap commands
- **Admin tools**: `/dimswap status`, `/dimswap reset <player> <group>`, `/dimswap reload`

## Installation

1. Drop `dimswap-fabric-X.Y.Z+MC.jar` or `dimswap-neoforge-X.Y.Z+MC.jar` into your server's `mods/` folder.
2. Optional: also drop on the client (only required if you want commands to autocomplete client-side; gameplay works server-only).
3. Start the server once to generate `config/dimswap.json`.
4. Edit the config to define your dimension groups (see below).
5. Reload with `/dimswap reload` or restart the server.

### Dependencies

- **Fabric**: Fabric Loader 0.16+, Fabric API, Minecraft 1.21.1. Incompatible with Sinytra Connector.
- **NeoForge**: NeoForge 21.1.x, Minecraft 1.21.1
- **Optional (Fabric)**: [Trinkets](https://modrinth.com/mod/trinkets) or [Accessories](https://modrinth.com/mod/accessories) — accessory slots are group-scoped. If Accessories is installed (including with its Trinkets compat layer), only Accessories is used so nothing is handled twice.
- **Optional (NeoForge)**: [Curios](https://modrinth.com/mod/curios) — Curios slots are group-scoped (`save.curios`).
- **Optional**: [Carry On](https://modrinth.com/mod/carry-on) — for group-scoping the block/entity a player is holding. Detected automatically; without it the mod still works for everything else.

## Configuration

`config/dimswap.json`:

```json
{
  "groups": {
    "default":  ["minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"],
    "creative": ["dimswap_creative:flat"]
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
    "carryOn": true
  },
  "aliases": [
    {"name": "creative", "dimension": "dimswap_creative:flat", "gamemode": "creative", "permissionLevel": 0},
    {"name": "survival", "dimension": "minecraft:overworld",   "gamemode": "survival", "permissionLevel": 0}
  ]
}
```

### `groups`

A map of group name → list of dimension IDs. Dimensions in the same group **share** state. Dimensions in different groups have **isolated** state. Any dimension not listed falls into the `default` group.

### `groupPortals`

By default a **nether or end portal** used inside a non-survival group (creative, a copy
world, …) would send the player to *survival's* nether/end — leaking them across groups.
DimSwap cancels that cross-group portal travel. This affects **portals only**: `/tp`,
aliases, and DimSwap's own teleports still cross groups normally.

If you have cloned a nether/end into the right group, point the group's portals at it here
so portals keep working *within* the group:

```json
{
  "groupPortals": {
    "creative": { "nether": "dimswap_creative:nether", "end": "dimswap_creative:end" },
    "copy":     { "nether": "dimswap_copy:nether" }
  }
}
```

When a group (or a given portal kind) has no mapping, that cross-group portal simply does
nothing. The player keeps their current coordinates on redirect, so lay the destination
out to match. Applies on `/dimswap reload`; defaults to empty.

> **Note:** a portal *inside* the mapped nether/end copy won't automatically send the
> player back to the group's overworld (only the real `minecraft:the_nether`/`the_end`
> have that return behaviour) — use an alias/command to return.

### `save`

Toggles for which player state fields to swap. `health: false` (default) leaves the player at their current health when crossing — flip to `true` if you want hardcore-style health-per-world.

### `aliases`

Define shortcut commands. Each alias becomes a top-level command (e.g. `/creative`) that teleports the player to the target dimension at the target gamemode. `permissionLevel: 0` means anyone can use it; `2` is op-only.

> **Note**: aliases are registered at server startup. Adding/removing aliases requires a server restart. Changes to `groups` and `save` apply via `/dimswap reload`.

### `copyFromBlacklist` / `copyToBlacklist`

Optional lists of dimension IDs that guard `/dimswap clone`:

- `copyFromBlacklist` — dimensions that may **never be used as a clone source**.
- `copyToBlacklist` — dimensions that may **never be overwritten as a clone target**.

```json
{
  "copyFromBlacklist": ["minecraft:the_end"],
  "copyToBlacklist": ["minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"]
}
```

A clone that touches a blacklisted dimension is rejected with a message before any files
are copied. Both lists apply via `/dimswap reload` and default to empty (nothing blocked).
Blacklisting your real survival dimensions as targets is a good safety net against an
accidental `/dimswap clone` overwriting them.

### `opGroups` / `permanentAdmins`

Optional operator management tied to DimSwap groups:

- `opGroups` — a list of **group names**. Any player entering a dimension in one of
  these groups is automatically granted operator status, and de-opped again the moment
  they leave for a non-op group. Handy for creative/copy worlds. DimSwap only ever
  revokes op it granted itself, so a player opped from the console keeps their op.
- `permanentAdmins` — a list of **player names** (case-insensitive) that are opped on
  login and are **never** auto-de-opped by DimSwap.

```json
{
  "opGroups": ["creative", "copy"],
  "permanentAdmins": ["Notch"]
}
```

Both apply on `/dimswap reload` (op state is re-evaluated on the next login or dimension
change) and default to empty.

## Contextual Return (automatic)

Contextual Return is fully automatic — there is nothing to configure. Whenever a player
crosses between groups, DimSwap records where they came from — the exact source
dimension and position — in their persistent NBT (`ReturnContext`). When a return alias
(e.g. `/survival`) targets the group that record points back to, the player is sent
**back to that recorded spot** instead of the alias's fixed dimension.

Example: standing in the Nether, `/creative` then `/survival` returns you to the
Nether — not the Overworld. `End` → `/creative` → `/survival` returns you to the End.
The alias's configured `dimension` becomes a fallback used only when there is no
recorded context (or the recorded dimension no longer exists).

The context survives death, respawn, logout, and server restart, and is only consumed
when the player actually returns to the recorded group (dying in Creative keeps it
intact). A group's own saved position is not re-applied on a return, so you land exactly
where the return sends you.

> **Multiple groups**: the context records only the most recent excursion. With three or
> more groups, hopping `A → B → C` records the return point as `B`, not `A`.

## Death, respawn, and spawn points

DimSwap treats a player's **group as the boundary for respawn**, so vanilla's single
global spawn point can't drag a player across groups:

- **Death stays in-group** — the group you die in is the group you respawn in. A
  Survival death never respawns you in a Creative dimension, and vice-versa, no matter
  which spawn point vanilla would otherwise pick. Works for every death cause and for
  both `keepInventory=true` and `keepInventory=false`.
- **Group-scoped spawn points** — beds, respawn anchors and `/spawnpoint` are recorded
  per group. You can hold a Survival bed spawn AND a separate Creative spawn at the same
  time without one overwriting the other. If a group has no personal spawn set, its
  first configured dimension's world spawn is used.
- **Persistence** — group snapshots, `ReturnContext`, and per-group spawn points all
  live in persistent player NBT under a single `DimSwap` compound, and are copied onto
  the fresh player Minecraft creates on respawn, so nothing is lost to death.

## Carry On integration

If [Carry On](https://modrinth.com/mod/carry-on) is installed, DimSwap treats the
block or entity a player is holding as **group-scoped state**, closing an item-dupe
hole:

- Carry On stores the held payload in a per-player data attachment that normally
  follows the player across a dimension change. Left alone, a player could pick up a
  chest of diamonds in Survival, `/creative`, `/survival`, place it down, and repeat
  for infinite loot.
- DimSwap snapshots that payload into the **source** group's saved state on the way
  out, and restores the **destination** group's payload (or clears it, on a first
  visit) on the way in. The carried thing stays with the group it belongs to — cross
  a boundary and your hands are empty on the other side; come back and it's there
  again. No duplication.
- Toggle with the `carryOn` save flag (default `true`); it can also be per-group via
  `groupOverrides`. The whole integration is inert if Carry On isn't loaded.

> **Cosmetic note**: placement is server-authoritative, so the dupe is fully
> prevented the instant you cross a group boundary. On its 1.21.1 build Carry On
> re-syncs a player's own held-item render on relog, death, re-pickup, or the next
> place attempt — so immediately after a swap your client may briefly still draw the
> old carried model even though the server already cleared it. It corrects itself on
> the next Carry On sync; nothing can actually be placed or duplicated in the
> meantime.

## Created worlds

```
/dimswap world create <name> <group> [flat|normal]   (op 4)
/dimswap world delete <name>
/dimswap world list
```

- `flat` (default) is vanilla's classic superflat; `normal` uses the overworld's generator and seed (a fresh copy of the overworld's terrain).
- The world is `dimswap:<name>`, saved in `dimensions/dimswap/<name>` like any datapack dimension, and added to `<group>` in `config/dimswap.json`.
- The list lives in `<world>/dimswap_worlds.json`; the worlds are re-created on every start before players load, so logging out inside one is safe.
- Time and weather follow the overworld, like every vanilla non-overworld dimension.
- `delete` moves players inside to the overworld spawn, unloads the world and deletes its folder. This cannot be undone.

## Per-group gamerules, time and weather

On by default (`"groupGameRules": {"enabled": true}`; set it to `false` to go back to vanilla's single global rules).

**`/gamerule` works on the group you are in.** Run `/gamerule keepInventory true` while standing in the creative group and only the creative group changes; `/gamerule keepInventory` shows the value for the group you are in. The value is stored in `config/dimswap.json` under `groupGameRules.rules.<group>`, never in `level.dat`. Rules a group has not set follow the normal global value. From the console or a command block, `/gamerule` applies to the group of the overworld (or of the dimension the command runs in, e.g. `/execute in <dim> run gamerule ...`).

**`/time` and `/weather` too.** Every group other than the overworld's own keeps its own clock and weather, shared by all of that group's dimensions and saved in `world/data/dimswap_group_clock.dat`. It starts from the overworld's current time/weather. `/time set|add` and `/weather` only affect the group you run them in; `doDaylightCycle` and `doWeatherCycle` set with `/gamerule` decide whether that group's clock/weather advance.

You can also manage them from anywhere:

```
/dimswap gamerule <group>                     list overrides
/dimswap gamerule <group> <rule>              show override, global and effective value
/dimswap gamerule <group> <rule> <value>      set an override
/dimswap gamerule <group> <rule> reset        remove it
```

Details:
- `keepInventory` on death is decided by the group you **died** in.
- `doImmediateRespawn`, `doLimitedCrafting` and `reducedDebugInfo` are re-sent to the client when you change groups or respawn, since vanilla only sends them at login.
- Rules Minecraft only reads globally or from the overworld are not per-group, so `/gamerule` handles them the vanilla way: `sendCommandFeedback`, `maxCommandChainLength`, `commandModificationBlockLimit`, `logAdminCommands`, `spawnRadius`, `spawnChunkRadius`.
- Unknown rules or bad values in the config are logged once and ignored. Rules added by other mods are supported.
- Works server-side only; no client mod needed.

## Advancement lock

While a player stands in a **locked** group, no advancement criterion can be awarded to them, by gameplay or by `/advancement grant`. That also stops the recipes advancements unlock. Every group except the overworld's own group is locked unless you say otherwise:

```
/dimswap advancements <group>                query
/dimswap advancements <group> lock|allow     set
/dimswap advancements <group> reset          back to the default
```

or `"advancementLock": {"creative": true, "minigames": false}` in the config. Existing progress is untouched.

## World border

Each group has its own border, shared by all of its dimensions. Vanilla makes every dimension follow the overworld's border; DimSwap lets only the overworld's group do that. `/worldborder` acts on the level you run it in and the rest of its group follows. Presets are applied at startup and on reload:

```
/dimswap border <group>                 show
/dimswap border <group> set <size>      preset (blocks)
/dimswap border <group> reset           remove the preset
```

or `"groupBorders": {"creative": {"size": 1000, "centerX": 0, "centerZ": 0}}` (`damagePerBlock` and `warningBlocks` are optional).

## Permissions (LuckPerms)

With [LuckPerms](https://luckperms.net/) installed, each command checks a node first: `dimswap.command.<go|reload|status|reset|clone|import|world|gamemode|difficulty|gamerule|advancements|border|editor>` and `dimswap.alias.<alias name>`. A node that is explicitly `true` or `false` for the player wins. If it is not set, or LuckPerms is not installed, the usual op level decides (the table below), so installing it never locks anyone out. Console and command blocks always use op levels.

## Safety checks

- A bad `dimswap.json` (also from the web editor) is rejected or ignored instead of resetting every group to `default`: `/dimswap reload` keeps the previous settings and logs the error, the editor refuses to save it.
- DimSwap remembers which group a player's live inventory belongs to. If they log in somewhere vanilla moved them (their dimension was deleted) or you move their dimension to another group, their old group's items are saved and the right group's are loaded instead of leaking across.
- Group names are limited to `A-Z a-z 0-9 _ . -`; a few names that collide with keys in the player data are reserved.
- The item on the cursor and in the crafting grid is saved with the group you leave.

## Commands

| Command | Permission | Description |
|---|---|---|
| `/dimswap go <dim> [gamemode]` | op (2) | Teleport to a dimension, optionally set gamemode |
| `/dimswap reload` | op (2) | Reload config from disk |
| `/dimswap status [player]` | op (2) | Show which groups have saved snapshots for a player |
| `/dimswap reset <player> <group>` | op (2) | Wipe a player's snapshot for a group |
| `/dimswap clone <source> <target>` | op (4) | Copy `source`'s world files onto `target`, **mirror every player's source-group state into the target group**, then restart. Only allowed when the two dimensions are in **different** groups; also refuses blacklisted source/target dimensions. |
| `/dimswap import <dim>` | op (4) | After manually dropping a custom map into a copy dimension's folder, clear every player's saved state for that dimension's group (snapshot, per-group spawn, matching ReturnContext) — online and offline — so everyone enters the new map clean, then restart. |
| `/dimswap advancements <group> [lock\|allow\|reset]` | op (2) | Lock or allow advancements in a group |
| `/dimswap border <group> [set <size>\|reset]` | op (2) | Show, preset or clear a group's world border |
| `/<alias>` | configurable | Run a configured alias (e.g. `/creative`, `/survival`) |

## Caveats and known limitations

- **Player must be a `ServerPlayer`** — client-only/integrated-server-only flows are not supported.
- **Riding entities**: when a player changes dimensions while riding, vanilla dismounts them before the transfer. DimSwap doesn't preserve "what they were riding."
- **Mod-added attachments outside Trinkets, Accessories and Carry On**: if a third-party mod stores player state in its own component or attachment, DimSwap does not capture it unless there's a dedicated compat layer (currently Trinkets, Accessories and Carry On). PRs welcome to add more.
- **Position memory** only restores if the saved-dim matches the destination dim (sanity check). Cross-dim portal travel during a swap stays consistent.
- **First visit** to a group always wipes — there's no concept of "starting equipment" per group. Use a separate kit mod or vanilla loot table for first-visit gear.

## Building from source

```sh
./gradlew build
# Output: fabric/build/libs/dimswap-fabric-<version>.jar
#         neoforge/build/libs/dimswap-neoforge-<version>.jar
```

Requires JDK 21. Layout: `common/` (shared code, mixins, resources; compiled into both jars), `fabric/` and `neoforge/` (entrypoint, `Platform` implementation, accessory-slot compat). Loader differences go behind `me.badpa.dimswap.platform.Platform`; loader events are forwarded to `DimSwap.on*`. Test with `./gradlew :fabric:runServer` or `:neoforge:runServer`.

## License

MIT — see `LICENSE`.

## Credits

Created out of necessity for a small Create-mod survival server that wanted a creative testing world without inventory contamination. The architecture is intentionally simple: a save event, a restore event, and per-player NBT storage.

Fabric port, multiloader merge, Trinkets/Accessories support, created worlds and per-group gamerules, time and weather by V-lpen. Original DimSwap © 2026 Amirreza, MIT — see LICENSE.
