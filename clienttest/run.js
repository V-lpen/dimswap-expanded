// DimSwap client test: starts the NeoForge dev server (neoforge/run), joins two Mineflayer bots
// (Alice = op, Bob = player) and plays through the player-facing features.
// usage: node clienttest/run.js [neoforge|fabric]   (from the repo root; MC 1.21.1 branch)
'use strict';
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');
const mineflayer = require('mineflayer');
const { Vec3 } = require('vec3');

const loader = process.argv[2] || 'neoforge';
const repo = path.resolve(__dirname, '..');
const runDir = path.join(repo, loader, 'run');
const VERSION = '1.21.1';
const PORT = 25565;

const results = [];
function check(name, ok, detail) {
  results.push({ name, ok: !!ok });
  console.log(`[CLIENTTEST] ${ok ? 'PASS' : 'FAIL'} ${name}${!ok && detail ? ' — ' + detail : ''}`);
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function until(fn, ms = 10000, step = 100) {
  const t = Date.now();
  while (Date.now() - t < ms) {
    try { if (await fn()) return true; } catch (_) { /* retry */ }
    await sleep(step);
  }
  return false;
}

// ── test config ──────────────────────────────────────────────────────────
const cfgPath = path.join(runDir, 'config', 'dimswap.json');
const cfgBackup = cfgPath + '.clienttest-bak';
function writeConfig() {
  if (fs.existsSync(cfgPath) && !fs.existsSync(cfgBackup)) fs.copyFileSync(cfgPath, cfgBackup);
  fs.rmSync(path.join(runDir, 'world'), { recursive: true, force: true });
  fs.rmSync(path.join(__dirname, `server-${loader}.log`), { force: true });
  const cfg = {
    groups: {
      default: ['minecraft:overworld', 'minecraft:the_nether', 'minecraft:the_end'],
      creative: [],
    },
    aliases: [
      { name: 'creative', type: 'go', group: 'creative', gamemode: 'creative', permissionLevel: 0 },
      { name: 'survival', type: 'go', group: 'default', gamemode: 'survival', permissionLevel: 0 },
    ],
    groupPortals: {
      creative: { nether: 'dimswap:cre_nether', end: 'dimswap:cre_end', overworld: 'dimswap:cre', netherScale: 8 },
    },
    displayNames: { creative: '&bCreative' },
    groupPvp: { creative: false },
  };
  fs.mkdirSync(path.dirname(cfgPath), { recursive: true });
  fs.writeFileSync(cfgPath, JSON.stringify(cfg, null, 2));
}
function restoreConfig() {
  if (fs.existsSync(cfgBackup)) fs.renameSync(cfgBackup, cfgPath);
}

// ── server ───────────────────────────────────────────────────────────────
let server;
const serverLog = [];
function stopServer() {
  return new Promise((r) => {
    if (!server || server.exitCode !== null) return r();
    server.on('exit', r); cmd('stop'); setTimeout(r, 120000);
  });
}
function startServer() {
  return new Promise((resolve, reject) => {
    server = spawn('cmd', ['/c', path.join(repo, 'gradlew.bat'), `:${loader}:runServer`, '--console=plain'],
      { cwd: repo, stdio: ['pipe', 'pipe', 'pipe'] });
    const logFile = fs.createWriteStream(path.join(__dirname, `server-${loader}.log`), { flags: 'a' });
    let buf = '';
    const onData = (d) => {
      logFile.write(d);
      buf += d.toString();
      let i;
      while ((i = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, i); buf = buf.slice(i + 1);
        serverLog.push(line);
        if (line.includes('Done (') && line.includes('For help')) resolve();
      }
    };
    server.stdout.on('data', onData);
    server.stderr.on('data', onData);
    server.once('exit', () => reject(new Error('server exited before start')));
    setTimeout(() => reject(new Error('server start timeout')), 15 * 60 * 1000);
  });
}
function cmd(line) { server.stdin.write(line + '\n'); }
async function console_(line, ms = 400) { cmd(line); await sleep(ms); }

// ── bots ─────────────────────────────────────────────────────────────────
function join(username) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: PORT, username, version: VERSION, auth: 'offline' });
    bot.msgs = [];
    bot.actionBars = [];
    bot.on('messagestr', (m, pos) => {
      if (pos === 'game_info') bot.actionBars.push(m); else bot.msgs.push(m);
    });
    bot.on('actionBar', (m) => bot.actionBars.push(m.toString()));
    bot._client.on('action_bar', (p) => bot.actionBars.push(JSON.stringify(p)));
    const world = (p) => { const ws = p.worldState || p; const w = ws.name || ws.worldName; if (w) bot.worldName = w.replace(/^minecraft:/, ''); };
    bot._client.on('login', world);
    bot._client.on('respawn', world);
    const timer = setTimeout(() => { bot.end(); reject(new Error(username + ' did not finish logging in within 60 s')); }, 60000);
    bot.once('spawn', () => { clearTimeout(timer); resolve(bot); });
    bot.once('kicked', (r) => reject(new Error(username + ' kicked: ' + JSON.stringify(r))));
    bot.once('error', reject);
  });
}
async function placeSign(bot, pos) {
  await console_(`give ${bot.username} oak_sign 1`, 800);
  const sign = bot.inventory.items().find((i) => i.name === 'oak_sign');
  await bot.equip(sign, 'hand');
  const ground = bot.blockAt(pos.offset(0, -1, 0));
  await bot.lookAt(ground.position.offset(0.5, 1, 0.5));
  try { await bot.placeBlock(ground, new Vec3(0, 1, 0)); } catch (_) { /* placement event may time out */ }
  await sleep(800);
  return bot.blockAt(pos);
}
const said =(bot, re, since = 0) => bot.msgs.slice(since).some((m) => re.test(m));
const dim = (bot) => String(bot.worldName);

async function run() {
  writeConfig();
  console.log('[CLIENTTEST] starting server…');
  await startServer();
  await console_('dimswap world create cre creative flat', 1500);
  await console_('dimswap world create cre_nether creative void', 1500);
  await console_('dimswap world create cre_end creative void', 1500);
  await stopServer(); // aliases to the new group are picked up on start
  await startServer();
  await console_('gamerule doMobSpawning false');
  await console_('difficulty peaceful');

  const alice = await join('Alice');
  const bob = await join('Bob');
  await console_('op Alice', 800);
  check('bots joined a NeoForge server without a client mod', alice.entity && bob.entity);

  // ── group alias + "Entering" + display name ──
  await console_('give Bob diamond 3', 800);
  let n = bob.msgs.length;
  bob.chat('/creative');
  check('alias /creative moves Bob to the creative group', await until(() => dim(bob) === 'dimswap:cre'), dim(bob));
  check('Bob is in creative mode there', await until(() => bob.game.gameMode === 'creative'), bob.game.gameMode);
  check('Bob\'s default inventory is swapped out', await until(() => !bob.inventory.items().some((i) => i.name === 'diamond')));
  check('"Entering" action-bar message shown', await until(() => bob.actionBars.some((m) => /Entering/i.test(m)) || said(bob, /Entering/i, n), 4000),
    JSON.stringify(bob.actionBars.slice(-3)));
  check('tab list shows Bob\'s group display name', await until(() => {
    const p = alice.players.Bob; return p && p.displayName && /Creative/.test(p.displayName.toString());
  }, 5000), alice.players.Bob && alice.players.Bob.displayName && alice.players.Bob.displayName.toString());
  n = alice.msgs.length;
  bob.chat('hello from creative');
  check('chat shows the group prefix', await until(() => said(alice, /Creative.*hello from creative/, n), 4000), alice.msgs.slice(n).join(' | '));

  // ── who ──
  n = alice.msgs.length;
  alice.chat('/dimswap who');
  check('/dimswap who lists Bob under creative', await until(() => said(alice, /Bob/, n), 3000), alice.msgs.slice(n).join(' | '));

  // ── in-game editor without DimSwap on the client ──
  n = alice.msgs.length;
  alice.chat('/dimswap editor');
  check('/dimswap editor tells a vanilla client to install DimSwap', await until(() => said(alice, /needs DimSwap installed on your client/i, n), 3000),
    alice.msgs.slice(n).join(' | '));

  // ── group PvP off ──
  alice.chat('/creative');
  await until(() => dim(alice) === 'dimswap:cre');
  await console_('gamemode survival Bob');
  await console_('gamemode survival Alice');
  await console_('tp Alice Bob', 1000);
  await until(() => bob.game.gameMode === 'survival');
  const hp = bob.health;
  for (let i = 0; i < 3; i++) { alice.attack(bob.entity && alice.nearestEntity((e) => e.username === 'Bob')); await sleep(600); }
  check('PvP off in creative: Bob takes no damage', bob.health >= hp, `${hp} -> ${bob.health}`);
  await console_('gamemode creative Bob');
  await console_('gamemode creative Alice');

  // ── anchors + spawn ──
  await console_('execute in dimswap:cre run tp Alice 20 -60 20', 1000);
  n = alice.msgs.length;
  alice.chat('/dimswap anchor set hub public');
  await until(() => said(alice, /hub/i, n), 3000);
  bob.chat('/dimswap anchor go hub');
  check('Bob uses a public anchor', await until(() => bob.entity.position.distanceTo(new Vec3(20, -60, 20)) < 2, 5000),
    bob.entity.position.toString());
  bob.chat('/dimswap spawn');
  check('/dimswap spawn moves Bob away from the anchor', await until(() => bob.entity.position.distanceTo(new Vec3(20, -60, 20)) > 3, 5000));

  // ── sign portals ──
  const base = alice.entity.position.floored();
  const signPos = base.offset(2, 0, 0);
  await console_(`execute in dimswap:cre run setblock ${signPos.x} ${signPos.y - 1} ${signPos.z} stone`);
  const signBlock = await placeSign(alice, signPos);
  check('sign placed for Alice', signBlock && /sign/.test(signBlock.name), signBlock && signBlock.name);
  n = alice.msgs.length;
  alice.updateSign(signBlock, '[DimSwap]\ngroup:default', true);
  check('op can create a DimSwap sign', await until(() => said(alice, /sign created/i, n), 4000), alice.msgs.slice(n).join(' | '));
  // Bob tries to make one
  const sign2 = signPos.offset(0, 0, 2);
  await console_(`execute in dimswap:cre run setblock ${sign2.x} ${sign2.y - 1} ${sign2.z} stone`);
  await console_(`execute in dimswap:cre run tp Bob ${sign2.x + 1} ${sign2.y} ${sign2.z}`, 1500);
  const s2 = await placeSign(bob, sign2);
  n = bob.msgs.length;
  bob.updateSign(s2, '[DimSwap]\nspawn', true);
  check('non-op cannot create a DimSwap sign', await until(() => said(bob, /may not create/i, n), 4000), bob.msgs.slice(n).join(' | '));
  // Bob clicks Alice's sign
  await console_(`execute in dimswap:cre run tp Bob ${signPos.x + 1} ${signPos.y} ${signPos.z}`, 1500);
  await bob.lookAt(signPos.offset(0.5, 0.5, 0.5));
  try { await bob.activateBlock(bob.blockAt(signPos)); } catch (_) { /* reach errors are fine if the click landed */ }
  check('clicking the sign takes Bob to the default group', await until(() => dim(bob) === 'overworld', 5000), dim(bob));
  check('Bob\'s diamonds are back in default', await until(() => bob.inventory.items().some((i) => i.name === 'diamond'), 3000));

  // ── access rules ──
  await console_('dimswap access creative whitelist add Alice', 800);
  n = bob.msgs.length;
  bob.chat('/creative');
  await sleep(2000);
  check('whitelist keeps Bob out of creative', dim(bob) === 'overworld', dim(bob));
  check('Bob is told why', said(bob, /can't enter|cannot enter|Creative/i, n), bob.msgs.slice(n).join(' | '));
  await console_('dimswap access creative reset', 800);

  // ── inventory editor ──
  await console_('gamemode creative Alice');
  n = alice.msgs.length;
  bob.chat('/creative'); // Bob's default inventory (with diamonds) becomes a saved snapshot
  await until(() => dim(bob) === 'dimswap:cre');
  const winP = new Promise((r) => alice.once('windowOpen', r));
  alice.chat('/dimswap inv Bob default');
  const win = await Promise.race([winP, sleep(5000).then(() => null)]);
  check('inv editor opens for an offline-group snapshot', !!win, alice.msgs.slice(n).join(' | '));
  if (win) {
    const slots = win.slots.slice(0, 45);
    const di = slots.findIndex((s) => s && s.name === 'diamond');
    check('editor shows Bob\'s default diamonds', di >= 0);
    if (di >= 0) {
      const empty = slots.findIndex((s, i) => i < 36 && i !== di && !s);
      await alice.clickWindow(di, 0, 0);
      await alice.clickWindow(empty, 0, 0);
      await sleep(300);
      alice.closeWindow(win);
      await sleep(800);
      bob.chat('/survival');
      await until(() => dim(bob) === 'overworld');
      await sleep(800);
      const moved = bob.inventory.slots.findIndex((s) => s && s.name === 'diamond');
      check('editor move is saved to Bob\'s default inventory', moved >= 0, `slot ${moved}`);
    }
  }

  // ── InvView handoff (only when inv_view is in run/mods) ──
  if (process.env.INVVIEW) {
    if (dim(bob) !== 'overworld') { bob.chat('/survival'); await until(() => dim(bob) === 'overworld'); }
    n = alice.msgs.length;
    const liveP = new Promise((r) => alice.once('windowOpen', r));
    alice.chat('/dimswap inv Bob default');
    const live = await Promise.race([liveP, sleep(5000).then(() => null)]);
    check('InvView: live inventory opens through InvView', !!live, alice.msgs.slice(n).join(' | '));
    if (live) {
      check('InvView: window shows Bob\'s diamonds', live.slots.some((s) => s && s.name === 'diamond'));
      const closedP = new Promise((r) => alice.once('windowClose', () => r(true)));
      bob.chat('/creative');
      check('InvView: viewer closed when Bob changes group',
        await Promise.race([closedP, sleep(5000).then(() => false)]));
      bob.chat('/survival');
      await until(() => dim(bob) === 'overworld');
      check('InvView: Bob still has his diamonds after the handoff',
        await until(() => bob.inventory.items().some((i) => i.name === 'diamond'), 3000));
    }
  }

  // ── per-group permissions: Bob loses /dimswap who in creative only ──
  // LUCKPERMS=1: LuckPerms context dimswap:group; FTBRANKS=1: FTB Ranks condition dimswap_group
  const permScenario = async (label, setup, cleanup) => {
    if (dim(bob) !== 'overworld') { bob.chat('/survival'); await until(() => dim(bob) === 'overworld'); }
    for (const c of setup) await console_(c, 1200);
    await sleep(1500);
    const whoWorks = async () => {
      const k = bob.msgs.length;
      bob.chat('/dimswap who');
      await until(() => bob.msgs.length > k, 3000);
      await sleep(300);
      const out = bob.msgs.slice(k).join(' | ');
      return { ok: /Bob/.test(out) && !/Unknown|incomplete|permission/i.test(out), out };
    };
    let r = await whoWorks();
    check(`${label}: /dimswap who allowed in default`, r.ok, r.out);
    bob.chat('/creative');
    await until(() => dim(bob) === 'dimswap:cre');
    await sleep(1000);
    r = await whoWorks();
    check(`${label}: /dimswap who denied in creative`, !r.ok, r.out);
    bob.chat('/survival');
    await until(() => dim(bob) === 'overworld');
    await sleep(1000);
    r = await whoWorks();
    check(`${label}: /dimswap who allowed again back in default`, r.ok, r.out);
    for (const c of cleanup) await console_(c, 800);
  };
  if (process.env.LUCKPERMS) {
    await permScenario('LuckPerms',
      ['lp user Bob permission set dimswap.command.who false dimswap:group=creative'],
      ['lp user Bob permission unset dimswap.command.who dimswap:group=creative']);
  }
  if (process.env.FTBRANKS) {
    await permScenario('FTB Ranks', [
      'ftbranks create creative_limits 100',
      'ftbranks node add creative_limits dimswap.command.who false',
      'ftbranks condition creative_limits {type:"dimswap_group",group:"creative"}',
      'ftbranks add Bob creative_limits',
    ], ['ftbranks delete creative_limits']);
  }

  // ── confirmations ──
  n = alice.msgs.length;
  alice.chat('/dimswap world delete cre_end');
  check('world delete asks for /dimswap confirm', await until(() => said(alice, /confirm/i, n), 3000), alice.msgs.slice(n).join(' | '));
  alice.chat('/dimswap cancel');
  await sleep(500);

  // ── group portals ──
  bob.chat('/creative');
  await until(() => dim(bob) === 'dimswap:cre');
  await console_('execute in dimswap:cre run tp Bob 80 -60 80', 1500);
  await console_('execute in dimswap:cre run fill 79 -61 79 81 -61 81 stone');
  await console_('execute in dimswap:cre run setblock 80 -60 80 nether_portal', 300);
  check('nether portal in creative goes to the creative nether copy',
    await until(() => dim(bob) === 'dimswap:cre_nether', 20000), dim(bob));
  const np = bob.entity.position;
  check('nether coordinates are divided by 8', Math.abs(np.x - 10) < 16 && Math.abs(np.z - 10) < 16, np.toString());
  // step off the exit portal (portal cooldown), then walk into a new one
  const q = np.floored().offset(6, 0, 0);
  await console_(`execute in dimswap:cre_nether run fill ${q.x - 1} ${q.y - 1} ${q.z - 1} ${q.x + 1} ${q.y - 1} ${q.z + 1} obsidian`);
  await console_(`execute in dimswap:cre_nether run tp Bob ${q.x + 0.5} ${q.y} ${q.z + 0.5}`, 3000);
  cmd(`execute in dimswap:cre_nether run setblock ${q.x} ${q.y} ${q.z} nether_portal`);
  check('nether portal in the copy leads back to the creative overworld',
    await until(() => dim(bob) === 'dimswap:cre', 20000), dim(bob));
  await sleep(1500);
  await console_('execute in dimswap:cre run tp Bob 200 -60 200', 1500);
  cmd('execute as Bob at Bob run setblock ~ ~ ~ end_portal');
  check('end portal goes to the creative end copy', await until(() => dim(bob) === 'dimswap:cre_end', 20000), dim(bob));
  await sleep(1500);
  const below = bob.blockAt(bob.entity.position.offset(0, -1, 0));
  check('end copy has the obsidian platform', below && below.name === 'obsidian', below && below.name);

  alice.quit(); bob.quit();
}

(async () => {
  let crashed = null;
  try { await run(); } catch (e) { crashed = e; console.log('[CLIENTTEST] ERROR', e && e.stack || e); }
  try { cmd('stop'); } catch (_) { /* ignore */ }
  await new Promise((r) => { if (!server) return r(); server.on('exit', r); setTimeout(r, 120000); });
  restoreConfig();
  const fails = results.filter((r) => !r.ok).length;
  const serverErrors = serverLog.filter((l) => /dimswap/i.test(l) && /(ERROR|Exception)/.test(l));
  serverErrors.slice(0, 10).forEach((l) => console.log('[CLIENTTEST] server: ' + l));
  console.log(`[CLIENTTEST] DONE ${results.length} checks, ${fails} failures${crashed ? ', crashed' : ''}, ${serverErrors.length} DimSwap error lines`);
  process.exit(fails || crashed ? 1 : 0);
})();
