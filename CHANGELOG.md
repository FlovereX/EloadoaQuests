# Changelog

## Unreleased
- Foreman quest progress now comes from the donation report sent by the updated Foreman script, with a unique ID per donation. The plugin no longer reads Foreman totals, so resets and wrong totals cannot complete quests. **The updated script is required for Foreman quest progress.**
- Existing progress, points and badges are unchanged. Player files stay at schema 1 with one added key, `donations.recent`, which 0.1.0 ignores.
- New hidden permission `eloadoa.quests.donation-report`.

## 0.1.0
- Daily and weekly personal quests with Eastern-time resets.
- Protected inventory journal, daily/weekly/lifetime tabs, cosmetic points and badges.
- Active-minute, unique-biome, fish, natural hostile mob and Foreman objectives.
- Configurable targets and points with per-period snapshots, UUID-based atomic persistence.
- Optional PlaceholderAPI and read-only Foreman integration, player-executed Core and Guilds shortcuts.
- No currency, item or guild/network XP rewards.
- Standalone regression harness and verification checklist.
