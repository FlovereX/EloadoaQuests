# EloadoaQuests 0.1.0

Personal daily and weekly survival quests for Eloadoa Network. Built for Paper 1.21.11 / Java 21. Install on the Eloadoa SMP Paper backend, not Velocity, Seven Crowns, or a separate verification server.

**[Download EloadoaQuests-0.1.0.jar](dist/EloadoaQuests-0.1.0.jar)**

## Install

1. Back up the server and stop the Eloadoa SMP Paper instance in Nexus.
2. Upload the JAR to `plugins/`. Do not remove EloadoaCore, EloadoaGuilds, EloadoaHub, EloadoaBridge or existing Skript files.
3. Start Paper. Confirm `EloadoaQuests 0.1.0 enabled` in the console.
4. Check `plugins/EloadoaQuests/config.yml`: only exact survival worlds belong in `survival-worlds`. Defaults match the current network (world, world_nether, world_the_end). Keep hub, creative and verification worlds out.
5. Join through Velocity as a normal Java or Bedrock player. Run `/quests`.

No extra ports, database, bot update or LuckPerms changes are required by default. No OP rights are granted.

## Quest journal

- `/quests`, `/quests daily`, `/quests weekly`, `/quests lifetime`, `/quests help`.
- `/equests` or `/eloadoaquests:quests` if another plugin owns /quests.
- Daily and weekly tabs display the objective, capped progress, completion state and points. Lifetime tab displays permanent badges and completion totals.
- Buttons open the existing Core profile, Guilds progress and Foreman command as the player, never as console. Optional integrations show unavailable if the plugin is missing.
- Cosmetic rank is earned automatically; no claim button or inventory reward. Quest points are not spent and do not affect money, items, guild XP or network XP.

| Objective | Daily | Weekly | Qualifying activity |
| --- | ---: | ---: | --- |
| Time Well Spent | 20 min | 120 min | Sampled active survival play |
| Explorer | 3 biomes | 10 biomes | Unique biome at an eligible active-minute sample |
| Angler | 4 fish | 20 fish | Actual cod, salmon, tropical fish or pufferfish fishing catch |
| Monster Hunter | 8 kills | 40 kills | Player-credited naturally spawned hostile mob defeats |
| Community Builder | 32 materials | 256 materials | Verified positive change from the existing Foreman /donate command |

Daily quests grant 5 cosmetic points each; weekly quests grant 20 each. Lifetime badges: Newcomer (0), Pathfinder (50), Adventurer (150), Veteran (400), Champion (1,000). They appear in the journal and optional PlaceholderAPI output; milestone title notification is cosmetic. No chat prefix or ranks are altered.

## Reset and configuration

Daily reset at midnight America/New_York, weekly at Monday midnight in the same zone. Daylight saving time is respected. No offline progress or missed-tick catch-up. Data is keyed by the authenticated player UUID, including Floodgate identities when connected through the trusted Velocity proxy.

Edit `config.yml` while stopped. Targets and reward-points are snapshotted per player and period; changes apply when that player's next daily or weekly period starts. Set a target to zero to disable it in new periods. Set a reward between 1 and 1,000; target limits are validated. If server time moves backward before the saved date, progress pauses until time catches up. Do not edit the journal to accelerate progress.

Permissions default true: `eloadoa.quests.use` controls the journal and earning; `eloadoa.quests.earn` controls earning only. Deny earn where appropriate through LuckPerms. The journal is view-only outside eligible worlds or modes. No staff grant/reset command is provided.

### Activity and abuse limits

Only online, alive, non-flying survival players with both permissions in allowed worlds earn progress. Active minutes require a qualifying block movement or interaction in each roughly minute-long interval. The first sample establishes a baseline; initial credit may take up to about two minutes as accounts are staggered across the minute. A long missed interval, teleport, death, world/mode transition, flight toggle, disconnect or date change prevents catch-up. Biomes count only once per period and are sampled on active-minute credit, not on every crossing or teleport. Fishing events are limited to one credit per five seconds; kills to one per two seconds. Spawner, command, egg, custom-spawned monsters and PvP do not count. Legitimate natural mob farms may still qualify; activity/fishing heuristics are not anti-cheat. We intentionally avoid mining/placement-count quests in this release because distinguishing natural from placed blocks persistently requires additional infrastructure.

Foreman hook reads the existing Skript v2 personal total and confirms the positive delta on the next tick after an eligible exact /donate command, coalescing duplicate commands. No previous donations are imported. It never edits Foreman data, places blocks or changes guild XP. Missing or incompatible Skript/Foreman data disables that integration; other quests continue. When the project is fully funded, the objective may become impossible; set foreman: 0 for future periods or plan a new project before keeping that objective enabled. This hook does not guarantee credit after a disconnect or crash between a successful donation and its confirmation tick.

## Optional integrations

- EloadoaCore and EloadoaGuilds: player-executed journal links; no direct mutation of either database.
- Skript: existing Foreman v2 read-only counter, enabled by default.
- PlaceholderAPI: `%eloadoaquests_points%`, `%eloadoaquests_badge%`, `%eloadoaquests_daily_completed%`, `%eloadoaquests_weekly_completed%`, `%eloadoaquests_daily_total%`, `%eloadoaquests_weekly_total%`. Online loaded players only; unavailable/stale data is blank. Optional TAB example: `"&7Quest Badge: &6%eloadoaquests_badge%"`.

Discord quest commands and cross-backend quests are not included in v0.1.0. The existing bot and network data formats are unchanged.

## Data safety

`plugins/EloadoaQuests/players/<UUID>.properties` is a versioned per-player snapshot with current daily/weekly goals, unique biome sets, progress, points and lifetime counts. Each changed snapshot is written to a temporary file, forced and atomically replaced before any completion notification. An unsupported atomic move, storage failure or corrupt data pauses the affected player's quests; review console errors and restore validated backups while stopped. No silent reset. A reconnect retries the read; do not delete data to bypass an error. Progress writes are synchronous for durability, capped by objective targets and rate limits; minute samplers are staggered to reduce tick spikes. Monitor disk latency during alpha. Do not share the directory between multiple active servers.

Stop and back up the plugin's data directory. To uninstall, stop Paper and remove only the Quests JAR; existing systems are unaffected. Keep data for future reinstall. Avoid global /reload.

## Verify before launch

- Use two non-OP accounts (Java and Bedrock). Confirm GUI opens, tabs work, and no clicks, shift-click, number swaps, drags or double clicks extract items. Confirm buttons execute correct player commands.
- Confirm active minutes and biome credit in allowed survival worlds; no progress in hub, creative, spectator, while AFK, or after teleport alone. Check duplicate biomes.
- Test actual fish, eligible natural monster kill, excluded spawner/egg kill, and accepted/failed Foreman donation. Confirm no rewards are duplicated by repeating a completed task or changing guilds.
- When a quest completes, confirm points, completion, and optional placeholder. Restart Paper and confirm progress persists; test rollover in a disposable environment, not by changing production clock.
- Test with integrations absent or disabled and with `eloadoa.quests.earn` denied. Check log and tick health. Keep Seven Crowns separate.

## Build

Java 21 and Maven 3.9+: `mvn clean verify`. JAR: `target/EloadoaQuests-0.1.0.jar`. The Maven test phase runs the standalone test harness. Local release JAR was compiled against the exact Paper 1.21.11 and PlaceholderAPI 2.11.6 dependencies using Eclipse ECJ; no dependency classes are bundled.

137 standalone checks passed, covering rollovers, caps, biome deduplication, config snapshots, badges, eligibility predicates, activity sampling, donation deltas, persistence, malformed files, failed writes, and restart reward idempotence. Live Paper GUI, integration and Bedrock testing are still required. Maven itself is not installed in the local release build environment.
