# Client test (Mineflayer bots)

Two real protocol clients, `Alice` (op) and `Bob`, join the NeoForge dev server (`neoforge/run`) and play through the player-facing features. Covered: group aliases and the inventory swap, the "Entering" message, display names in chat and the tab list, `who`, PvP per group, anchors and spawn, sign portals (create, deny, use), access rules, the inventory editor, confirmations, and nether and end portals inside a group's own copies.

```
cd clienttest && npm install && cd ..
node clienttest/run.js neoforge
```

- **Requirements:** MC 1.21.1 (`main` branch) and Node 18+. The `neoforge/run/server.properties` file needs `online-mode=false`, `white-list=false` and `enforce-secure-profile=false`.
- **Fresh world:** it wipes `neoforge/run/world`, writes its own `config/dimswap.json` and restores the old config afterwards. The server log goes to `clienttest/server-neoforge.log`.
- **InvView:** put `inv_view-*-neoforge+1.21.1.jar` in `neoforge/run/mods` and run with `INVVIEW=1` to add the InvView handoff checks.
- **LuckPerms:** run with `LUCKPERMS=1` and LuckPerms in `neoforge/run/mods` to check the `dimswap:group` context (Bob loses `/dimswap who` in creative only). LuckPerms-NeoForge 5.4.140, the last 1.21.1 build, currently kicks every player on NeoForge 21.1.222 and 21.1.248 ("Capability has not been initialised"), even without DimSwap. Until that's fixed the context is covered by the self-test on Fabric with LuckPerms-Fabric.
- **FTB Ranks:** put FTB Ranks, FTB Library and Architectury in `neoforge/run/mods` and run with `FTBRANKS=1` to check the `dimswap_group` rank condition.
- **Mods that need a client mod:** Relics, Curios and the like make the server refuse unmodded clients, so the bots can't join. Test those with the in-server self-test instead (`dimswap selftest`), which has Relics/Curios checks that run when those mods are loaded.
- **26.3:** not supported until Mineflayer supports that protocol.
