# DimSwap Expanded

**Per-dimension-group player state isolation for Fabric and NeoForge.**
Based on [DimSwap](https://github.com/ItzAmirreza/DimSwap) by Amirreza (MIT), extended with runtime world creation and per-group gamerules, time and weather. One repository, one shared code base: `common/` holds the mod, `fabric/` and `neoforge/` only hold the loader glue.
Save and restore inventory, ender chest, XP, potion effects, hunger, gamemode, position, and Trinkets / Accessories (Fabric) or Curios (NeoForge) slots automatically when a player crosses between configurable dimension groups.

> **Sinytra Connector?** The Fabric jar declares itself incompatible with Connector on purpose; use the NeoForge jar there.

Build a **creative test world that can't leak into survival** - or a hardcore zone with its own progression, or a minigame dimension with its own loadout - entirely server-side, no client mods required, no datapack hacks.

---

## Why this exists

Running a creative build world next to survival usually means a second server process, or accepting that creative items will leak into the survival world. DimSwap keeps them apart on one server.

DimSwap saves the player's full state right before a cross-group dimension change (at the start of `ServerPlayer#changeDimension`) and restores the destination group's state right after (Fabric's `AFTER_PLAYER_CHANGE_WORLD`). First-time visits get a clean wipe so nothing carries over.

## Features

- **Vanilla state**: main inventory + armor + offhand, ender chest, XP levels, active potion effects, food, air supply, fire ticks, gamemode, position
- **Trinkets / Accessories slots** (optional deps): every accessory slot (and Accessories cosmetic slots) saved and restored per group
- **Create worlds by command** - `/dimswap world create <name> <group> [flat|normal]` makes a new dimension instantly, no datapack, and puts it in a group
- **Per-group gamerules** (opt-in) - e.g. `keepInventory` on only in Creative, `doMobSpawning` off only in a build world
- **Carry On** (optional dep): the block/entity a player is holding is group-scoped too, so you can't carry a chest of loot from Survival into Creative and back to duplicate it
- **Advancement lock** - nothing can be earned while a player is in a non-overworld group (on by default), so a creative world cannot feed progress or recipes into survival
- **Per-group world border** - each group has its own border, shared by its dimensions, with an optional preset
- **LuckPerms** (optional) - every command has a `dimswap.*` node; unset nodes fall back to the normal op levels. The `dimswap:group` context (LuckPerms) or `dimswap_group` rank condition (FTB Ranks) sets any permission per group
- **Configurable**: which fields to swap, how dimensions are grouped, what commands to expose
- **Atomic & defensive**: failed save/restore wipes state defensively to prevent leaks; per-player NBT keeps snapshots scoped
- **Custom aliases**: define `/creative` and `/survival` (or any name) as one-shot teleport-and-swap commands
- **Admin tools**: `/dimswap status`, `/dimswap reset <player> <group>`, `/dimswap reload`

## Installation

1. Drop `dimswap-expanded-fabric-X.Y.Z+MC.jar` or `dimswap-expanded-neoforge-X.Y.Z+MC.jar` into your server's `mods/` folder.
2. Optional: also drop on the client. Players never need it to join; admins need it on their client for the in-game editor (`/dimswap editor`).
3. Start the server once to generate `config/dimswap.json`.
4. Edit the config to define your dimension groups (see below).
5. Reload with `/dimswap reload` or restart the server.

### Dependencies

- **Fabric**: Fabric Loader 0.16+, Fabric API, Minecraft 26.3. Incompatible with Sinytra Connector.
- **NeoForge**: NeoForge 26.3.x, Minecraft 26.3
- **Accessory slots** (Trinkets / Accessories / Curios) are not supported on 26.3 yet: there is no 26.3 build of those mods. The 1.21.1 branch (`main`) supports them.
- **Optional**: [Carry On](https://modrinth.com/mod/carry-on) - for group-scoping the block/entity a player is holding. Detected automatically; without it the mod still works for everything else.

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
world, …) would send the player to *survival's* nether/end - leaking them across groups.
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
nothing. Applies on `/dimswap reload`; defaults to empty.

Mapped portals behave like vanilla ones, inside the group (also for mobs and items):

- **Nether**: a portal in the group's overworld leads to its nether copy with coordinates
  divided by `netherScale` (default `8`), and a portal in the nether copy leads back to the
  group's overworld, multiplied. Vanilla finds or builds the exit portal.
- **End**: an end portal leads to the end copy's obsidian platform; the exit portal in the
  end copy (after the dragon) leads back to the player's spawn in the group.
- The group's "overworld" is `overworld` if you set it, else its first dimension that isn't
  the nether/end copy. It is also the group's spawn dimension.

```json
"groupPortals": {
  "creative": { "nether": "dimswap:c_nether", "end": "dimswap:c_end",
                "overworld": "dimswap:creative", "netherScale": 8 }
}
```

### `save`

Toggles for which player state fields to swap. `health: false` (default) leaves the player at their current health when crossing - flip to `true` if you want hardcore-style health-per-world.

### `aliases`

Define shortcut commands. Each alias becomes a top-level command (e.g. `/creative`) that teleports the player to the target dimension at the target gamemode. `permissionLevel: 0` means anyone can use it; `2` is op-only.

> **Note**: alias changes apply live, like everything else, after `/dimswap reload` or an editor save; players get the new command list at once. An alias named like an existing command (e.g. `spawn`) is merged into it and only goes away after a restart.

### `copyFromBlacklist` / `copyToBlacklist`

Optional lists of dimension IDs that guard `/dimswap clone`:

- `copyFromBlacklist` - dimensions that may **never be used as a clone source**.
- `copyToBlacklist` - dimensions that may **never be overwritten as a clone target**.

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

- `opGroups` - a list of **group names**. Any player entering a dimension in one of
  these groups is automatically granted operator status, and de-opped again the moment
  they leave for a non-op group. Handy for creative/copy worlds. DimSwap only ever
  revokes op it granted itself, so a player opped from the console keeps their op.
- `permanentAdmins` - a list of **player names** (case-insensitive) that are opped on
  login and are **never** auto-de-opped by DimSwap.

```json
{
  "opGroups": ["creative", "copy"],
  "permanentAdmins": ["Notch"]
}
```

Both apply on `/dimswap reload` (op state is re-evaluated on the next login or dimension
change) and default to empty.

## In-game editor

```
/dimswap editor      op 4 (or dimswap.command.editor)
```

Opens a config editor screen in the game. It needs DimSwap installed on your client (same version as the server). Players without it can still join; if you run the command without it, DimSwap tells you where to get it.

Tabs:

- **Groups**: groups and their dimensions. Add, move or remove dimensions (a picker cycles through loaded dimensions that are in no group); add, rename or delete groups. Renaming a group renames it in every per-group setting, op zone and alias.
- **Group settings**: display name, tab label, default game mode, difficulty, PvP, advancement lock, op zone, access rules, world border preset, portal destinations and nether scale, and what this group keeps apart from the global setting.
- **Gamerules**: per-group gamerule overrides next to the server's value, with a filter.
- **Aliases**: alias commands and where they go.
- **Players**: who is online, where, and buttons that open their group inventory or ender chest.
- **Global**: what every group keeps, chat prefix, confirmations, `/spawn`, sign portals, Axiom in creative, and the lists.
- **Raw JSON**: the whole file as text.

**Save** sends the config to the server, which checks it exactly like `/dimswap reload` does, keeps the previous file as `dimswap.json.bak`, and applies it at once (aliases included). If someone else changed the config while you were editing, you choose between their version and yours. Settings the forms don't know about are kept.

The server trusts nothing from the client: every message checks the editor permission again and must belong to the session the command opened; losing op ends the session, and sessions end after 30 minutes idle.

## Contextual Return (automatic)

Contextual Return is fully automatic - there is nothing to configure. Whenever a player
crosses between groups, DimSwap records where they came from - the exact source
dimension and position - in their persistent NBT (`ReturnContext`). When a return alias
(e.g. `/survival`) targets the group that record points back to, the player is sent
**back to that recorded spot** instead of the alias's fixed dimension.

Example: standing in the Nether, `/creative` then `/survival` returns you to the
Nether - not the Overworld. `End` → `/creative` → `/survival` returns you to the End.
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

- **Death stays in-group** - the group you die in is the group you respawn in. A
  Survival death never respawns you in a Creative dimension, and vice-versa, no matter
  which spawn point vanilla would otherwise pick. Works for every death cause and for
  both `keepInventory=true` and `keepInventory=false`.
- **Group-scoped spawn points** - beds, respawn anchors and `/spawnpoint` are recorded
  per group. You can hold a Survival bed spawn AND a separate Creative spawn at the same
  time without one overwriting the other. If a group has no personal spawn set, its
  first configured dimension's world spawn is used.
- **Persistence** - group snapshots, `ReturnContext`, and per-group spawn points all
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
  visit) on the way in. The carried thing stays with the group it belongs to - cross
  a boundary and your hands are empty on the other side; come back and it's there
  again. No duplication.
- Toggle with the `carryOn` save flag (default `true`); it can also be per-group via
  `groupOverrides`. The whole integration is inert if Carry On isn't loaded.

> **Cosmetic note**: placement is server-authoritative, so the dupe is fully
> prevented the instant you cross a group boundary. On its 1.21.1 build Carry On
> re-syncs a player's own held-item render on relog, death, re-pickup, or the next
> place attempt - so immediately after a swap your client may briefly still draw the
> old carried model even though the server already cleared it. It corrects itself on
> the next Carry On sync; nothing can actually be placed or duplicated in the
> meantime.

## Created worlds

```
/dimswap world create <name> <group> [flat|normal|void]   (op 4)
/dimswap world import <name> <group> <flat|normal|void> <folder>
/dimswap world delete <name>
/dimswap world unload <name>
/dimswap world load <name>
/dimswap world list
/dimswap world info [dim]
```

- `flat` (default) is vanilla's classic superflat; `normal` uses the overworld's generator and seed (a fresh copy of the overworld's terrain); `void` is empty.
- `import` turns an existing world folder (a downloaded map, a backup; the folder with `level.dat` and `region/`, path relative to the server folder) into a new world: its overworld region, entity and POI files are copied, the type is the generator for chunks the map doesn't have (`void` for most maps), and the map's spawn becomes the world's spawn. No restart needed.
- `unload` saves the world and takes it off the server (players inside go to the overworld spawn). It stays unloaded across restarts until `load`.
- `info` shows the group, who made it, players, loaded chunks, entities, spawn, border, difficulty, PvP, access and time.
- The world is `dimswap:<name>`, saved in `dimensions/dimswap/<name>` like any datapack dimension, and added to `<group>` in `config/dimswap.json`.
- The list lives in `<world>/dimswap_worlds.json`; the worlds are re-created on every start before players load, so logging out inside one is safe.
- Time and weather follow the overworld, like every vanilla non-overworld dimension.
- `delete` moves players inside to the overworld spawn, unloads the world and deletes its folder. This cannot be undone.

## Spawns and anchors

```
/dimswap spawn                       go to this dimension's spawn (else the group's)   everyone
/dimswap setspawn                    set this dimension's spawn where you stand          op 2
/dimswap setspawn reset [dim]        back to the world spawn
/dimswap anchor set <name> [public]  remember this spot                                  op 2
/dimswap anchor go <name>            go there (public anchors: everyone; others need dimswap.anchor.<name> or op 2)
/dimswap anchor public <name> true|false
/dimswap anchor delete <name>
/dimswap anchor list
```

- A group's spawn is the spawn of its home dimension (see `groupPortals.overworld`). It is where a player lands on a first visit through a group alias, and where they respawn in that group without a bed.
- Setting the overworld's spawn also moves vanilla's world spawn.
- With `"spawnCommand": true`, plain `/spawn` and `/setspawn` exist too (off by default so they don't clash with other mods).
- An alias can target an anchor: `{"name": "hub", "anchor": "hub"}`.
- Stored with the world in `dimswap_points.json`.

## Sign portals

Write `[DimSwap]` on the first line of a sign and a target on the second:

| Second line | Goes to |
|---|---|
| `anchor:<name>` or `<name>` | an anchor |
| `group:<group>` or `<group>` | where the player last was in that group (else its spawn) |
| `spawn` | the spawn of the group the player is in |
| `spawn:<dimension>` | that dimension's spawn |

Creating one needs `dimswap.sign.create` (op 2); the sign turns blue and is waxed. Clicking it needs `dimswap.sign.use` (everyone by default). Group access rules still apply. `"signs": false` turns them off.

## PvP, access and display names per group

```
/dimswap pvp <group> [on|off|reset]
/dimswap access <group>                                  show
/dimswap access <group> permission on|off|<op level>     need dimswap.access.<group> (or that op level)
/dimswap access <group> maxplayers <n>                   0 = no limit
/dimswap access <group> whitelist add|remove <player>
/dimswap access <group> message <text>
/dimswap access <group> reset
/dimswap displayname <group> <name>|reset                e.g. &bCreative
/dimswap who                                             players by group
```

- **PvP**: the group of the player being hit decides; groups without a setting use `pvp` from `server.properties`. (On 26.3 PvP is also the `pvp` gamerule, which DimSwap already keeps per group; `groupPvp` wins when both are set.)
- **Access** is checked on every way into a group: aliases, `/dimswap go`, `/tp`, signs, portals. Refused players stay where they are. A player who logs in inside a group they may no longer enter is moved to the overworld group's spawn. `dimswap.access.bypass` (or op 4) always gets in.
- **Display names** (with `&` colour codes) show before the player's name in chat (`"chatPrefix": false` to turn off), in the tab list, as an "Entering …" message and in `/dimswap who`.

```json
"groupPvp": { "creative": false },
"groupAccess": { "event": { "permission": true, "permissionLevel": 2, "maxPlayers": 20,
                            "whitelist": ["Steve"], "denyMessage": "The event hasn't started." } },
"displayNames": { "creative": "&bCreative" }
```

## Inventory editor

```
/dimswap inv <player> <group> [inventory|enderchest]      op 2
```

Opens any group's inventory or ender chest of a player, online or offline, in a chest window you can edit; changes are saved when you close it. The bottom row holds armour (feet → head) and the offhand.

- The group the player's live inventory belongs to is edited live. With [InvView](https://github.com/RazorPlay01/InvView-Forge-NeoForge) installed, that case opens InvView's own `/view inv|echest` instead.
- Before a player changes group, every window open on their inventories (DimSwap's or InvView's) is closed and saved, so an edit can never land in the wrong group.
- If an offline player logs in while you are editing their file, the window closes without saving (open it again).

## Max health and attributes

`"save": {"attributes": true}` (off by default) gives every group its own max health and other attributes: base values and permanent modifiers, as in the player file. Snapshots taken before you turned it on keep the player's current values.

## Confirmations

`world delete`, `clone`, `import` and `reset` ask for `/dimswap confirm` (clickable, 30 seconds; `/dimswap cancel` drops it). `"requireConfirm": false` turns that off.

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
- Server-wide rules are not per-group, so `/gamerule` handles them the vanilla way: admin and command rules (`send_command_feedback`, `command_block_output`, `command_blocks_work`, `log_admin_commands`, `max_command_sequence_length`, `max_command_forks`, `max_block_modifications`), the movement anti-cheat (`elytra_movement_check`, `player_movement_check`), and `respawn_radius`, which Minecraft reads from the overworld only. Overrides for them in the config are ignored with a warning, and the editor doesn't list them.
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

With [LuckPerms](https://luckperms.net/) installed, each command checks a node first: `dimswap.command.<go|reload|status|reset|clone|import|world|gamemode|difficulty|gamerule|advancements|border|editor|who|spawn|setspawn|anchor.list|anchor.set|pvp|access|displayname|inv>`, `dimswap.alias.<alias name>`, `dimswap.anchor.<name>`, `dimswap.sign.create|use`, `dimswap.access.<group>` and `dimswap.access.bypass`. A node that is explicitly `true` or `false` for the player wins. If it is not set, or LuckPerms is not installed, the usual op level decides (the table below), so installing it never locks anyone out. Console and command blocks always use op levels.

### Permissions per group (LuckPerms context)

DimSwap gives LuckPerms a context, `dimswap:group`, set to the group of the dimension the player is in. Any permission, DimSwap's or another mod's, can be granted or denied for one group only:

```
/lp group default permission set essentials.fly false dimswap:group=survival
/lp group builders permission set worldedit.* true dimswap:group=creative
/lp user Steve permission set dimswap.command.who false dimswap:group=event
```

The context updates the moment a player changes group, and the command list they see is resent then, so commands they lose disappear from their tab-complete. LuckPerms' own `world` context (the exact dimension) still works alongside it.

### Permissions per group (FTB Ranks)

> **26.3:** FTB Ranks has no build for this Minecraft version yet. DimSwap already reads its `dimswap.*` nodes from FTB Ranks; the `dimswap_group` condition below is in the 1.21.1 build and comes to this one once FTB Ranks does.

With [FTB Ranks](https://www.curseforge.com/minecraft/mc-mods/ftb-ranks-forge) installed, DimSwap adds a rank condition, `dimswap_group`: the rank is only active while the player is in that group. Everything the rank sets (DimSwap's nodes or another mod's) then applies in that group only.

```
/ftbranks create creative_limits 100
/ftbranks node add creative_limits dimswap.command.who false
/ftbranks condition creative_limits {type:"dimswap_group",group:"creative"}
/ftbranks add Steve creative_limits
```

Or in `ranks.snbt`: `condition: { type: "dimswap_group", group: "creative" }`.

DimSwap's own nodes (`dimswap.command.*`, `dimswap.alias.*`, …) are read from FTB Ranks too. LuckPerms and FTB Ranks are alternatives (both want to be the server's permission handler); if both are installed, LuckPerms decides first.

## Axiom in creative (optional)

Axiom's server side only gives its full tool set to ops (level 2) or to players with `axiom.*` permission nodes. WorldEdit has `use-in-creative` in `worldedit.properties`, which lets any creative-mode player use it. Axiom has no such option, so DimSwap adds one in `dimswap.json` (top level, default `false`):

```json
"axiomUseInCreative": true
```

While it's on, a non-op player in creative mode is treated as op by Axiom. Axiom re-checks this every tick, so leaving creative (for example by swapping to a survival group) takes the tools away at once. Without Axiom installed this does nothing. Tested with Axiom 6.1.3 (1.21.1 Fabric, and NeoForge through Sinytra Connector).

## Safety checks

- A bad `dimswap.json` (also from the in-game editor) is rejected or ignored instead of resetting every group to `default`: `/dimswap reload` keeps the previous settings and logs the error, the editor refuses to save it.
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
| `/dimswap import <dim>` | op (4) | After manually dropping a custom map into a copy dimension's folder, clear every player's saved state for that dimension's group (snapshot, per-group spawn, matching ReturnContext) - online and offline - so everyone enters the new map clean, then restart. |
| `/dimswap advancements <group> [lock\|allow\|reset]` | op (2) | Lock or allow advancements in a group |
| `/dimswap border <group> [set <size>\|reset]` | op (2) | Show, preset or clear a group's world border |
| `/dimswap world create\|import\|delete\|load\|unload\|list\|info` | op (4) | Manage worlds (see Created worlds) |
| `/dimswap spawn` / `setspawn` | everyone / op (2) | Spawns (see Spawns and anchors) |
| `/dimswap anchor go\|list` / `set\|delete\|public` | see above / op (2) | Anchors |
| `/dimswap pvp\|access\|displayname <group> ...` | op (2) | Per-group PvP, access, display name |
| `/dimswap editor` | op (4) | Open the in-game config editor (needs DimSwap on your client) |
| `/dimswap who` | everyone | Players by group |
| `/dimswap inv <player> <group> [inventory\|enderchest]` | op (2) | View and edit a group inventory |
| `/dimswap confirm` / `cancel` | - | Confirm or drop a destructive command |
| `/<alias>` | configurable | Run a configured alias (e.g. `/creative`, `/survival`) |

## Caveats and known limitations

- **Player must be a `ServerPlayer`** - client-only/integrated-server-only flows are not supported.
- **Riding entities**: when a player changes dimensions while riding, vanilla dismounts them before the transfer. DimSwap doesn't preserve "what they were riding."
- **Mod-added attachments outside Trinkets, Accessories and Carry On**: if a third-party mod stores player state in its own component or attachment, DimSwap does not capture it unless there's a dedicated compat layer (currently Trinkets, Accessories and Carry On). PRs welcome to add more.
- **Position memory** only restores if the saved-dim matches the destination dim (sanity check). Cross-dim portal travel during a swap stays consistent.
- **First visit** to a group always wipes - there's no concept of "starting equipment" per group. Use a separate kit mod or vanilla loot table for first-visit gear.

## Building from source

```sh
./gradlew build
# Output: fabric/build/libs/dimswap-expanded-fabric-<version>.jar
#         neoforge/build/libs/dimswap-expanded-neoforge-<version>.jar
```

Requires JDK 25 (the Gradle toolchain downloads it). Layout: `common/` (shared code, mixins, resources; compiled into both jars), `fabric/` and `neoforge/` (entrypoint, `Platform` implementation, accessory-slot compat). Loader differences go behind `me.badpa.dimswap.platform.Platform`; loader events are forwarded to `DimSwap.on*`. Test with `./gradlew :fabric:runServer` or `:neoforge:runServer`.

## License

MIT - see `LICENSE`.

## Credits

Created out of necessity for a small Create-mod survival server that wanted a creative testing world without inventory contamination. The architecture is intentionally simple: a save event, a restore event, and per-player NBT storage.

Fabric port, multiloader merge, Trinkets/Accessories support, created worlds and per-group gamerules, time and weather by V-lpen. Original DimSwap © 2026 Amirreza, MIT - see LICENSE.
