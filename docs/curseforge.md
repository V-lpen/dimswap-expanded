# DimSwap Expanded

_Summary (CurseForge, max 50 words): Keep separate inventories, progress, gamerules, time and weather for groups of dimensions on one server. Create worlds by command, add /creative style aliases, and edit it all in game. Server-side; Fabric and NeoForge._

**Separate inventories, progress and rules for groups of dimensions, on one server.**

Put your survival dimensions in one group and a creative build world in another. When a player walks through a portal or runs `/creative`, their survival inventory is put away and their creative one comes out. Nothing crosses over: not items, not XP, not effects, not the stack on their cursor.

DimSwap Expanded is server-side. Players can join with a vanilla client. It is based on [DimSwap](https://github.com/ItzAmirreza/DimSwap) by Amirreza (MIT) and adds world management, per-group rules and an in-game editor on top.

## What gets swapped

Each group keeps its own:

- Inventory, armor, offhand, cursor stack and crafting grid
- Ender chest
- XP, health, hunger, air, fire, potion effects
- Game mode and last position
- Accessory slots (Trinkets, Accessories or Curios)
- The block or mob held with Carry On
- Optionally max health and other attributes

Every part can be switched on or off globally and per group. A player's first visit to a group starts them clean.

## Worlds

- `/dimswap world create <name> <group> [flat|normal|void]` makes a new dimension right away. No datapack, no restart.
- Import an existing world folder, clone, reset, unload and delete worlds by command. Destructive commands ask for `/dimswap confirm`.
- Nether and end portals stay inside their group, or lead wherever you map them.
- Spawn points per dimension, named anchors, and sign portals.

## Per group settings

- **Gamerules**: `keepInventory` only in creative, no mob spawning in the build world, and so on. `/gamerule` run inside a group changes only that group.
- **Time and weather**: every group has its own clock and weather. `/time` and `/weather` stay inside the group.
- **Advancement lock**: nothing can be earned in a locked group, so a creative world can't unlock survival progress or recipes. Every group except the overworld's starts locked.
- **Difficulty, PvP, world border, default game mode**
- **Access rules**: a permission or op level to enter, a whitelist and a player cap
- **Display names** in chat and the tab list
- **Op zones**: players become op inside a group and lose it when they leave

Server-wide rules such as command feedback, admin logging and movement checks stay global, because a per-group value for them makes no sense.

## Aliases

Define commands like `/creative`, `/survival` or `/lobby` in the config. Each one sends the player to a group, optionally with a game mode and a permission level. Changes apply on `/dimswap reload`, no restart needed.

## In-game editor

`/dimswap editor` opens a config screen with tabs for groups, group settings, gamerules, aliases, online players, global settings and raw JSON. It checks your changes before saving and keeps a backup of the old file.

The editor is the one part that needs the mod on the client. Only the admin using it needs it. Players without the mod can still join; if they try the command they are told to install it. The server checks the permission on every message, so having the mod on your client gives you nothing on its own.

## Compatibility

| Mod | Loader | What happens |
|---|---|---|
| [Trinkets](https://www.curseforge.com/minecraft/mc-mods/trinkets) | Fabric | Trinket slots are saved per group |
| [Accessories](https://www.curseforge.com/minecraft/mc-mods/accessories) | Fabric | Accessory and cosmetic slots are saved per group. With its Trinkets layer installed, only Accessories is handled, so nothing is saved twice |
| [Curios](https://www.curseforge.com/minecraft/mc-mods/curios) | NeoForge | Curio slots are saved per group, and the client is resynced so curio effects end at once |
| [Carry On](https://www.curseforge.com/minecraft/mc-mods/carry-on) | Both | A carried block or mob belongs to the group it was picked up in, so you can't carry a chest of loot out of creative |
| [LuckPerms](https://luckperms.net/) | Both | Every command has a `dimswap.*` node. The `dimswap:group` context lets you grant or deny any permission per group |
| [FTB Ranks](https://www.curseforge.com/minecraft/mc-mods/ftb-ranks-forge) | Both | The `dimswap_group` rank condition makes a rank active only in one group, and `dimswap.*` nodes are read from it |
| [Axiom](https://axiom.moulberry.com/) | Both | Optional `axiomUseInCreative` setting gives non-op players Axiom while they are in creative, like WorldEdit's `use-in-creative` |
| [InvView](https://github.com/RazorPlay01/InvView-Forge-NeoForge) | Both | `/dimswap inv` hands the live inventory over to InvView's own screen |
| Sinytra Connector | NeoForge | Use the NeoForge jar. The Fabric jar refuses to load under Connector on purpose |

Without LuckPerms or FTB Ranks, normal op levels decide who can use what.

Mods that store player data in their own attachments are not swapped unless listed above.

## Versions

- Minecraft 1.21.1: Fabric and NeoForge
- Minecraft 26.3: Fabric and NeoForge

Fabric needs Fabric API.

## Getting started

1. Put the jar in the server's `mods` folder and start it once.
2. Edit `config/dimswap.json`, or run `/dimswap editor` with the mod on your client.
3. Create a world: `/dimswap world create build creative flat`
4. Add an alias so players can get there: `{"name": "creative", "group": "creative", "gamemode": "creative"}`
5. `/dimswap reload`

Every setting and command is documented in the README included with the source.

## License

MIT. Original DimSwap by Amirreza.
