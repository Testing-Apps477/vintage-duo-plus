# Donkey Kong Country 2 companion: where the numbers come from

All addresses are in bank `$7E` (the pack adds `0x7E0000`).

| What | Address | Source |
|---|---|---|
| Lives | `$08BE` | Action Replay code "Infinite Lives" `7E08BE63`; read by the Archipelago client |
| Banana coins, Kremkoins, DK coins | `$08CA`, `$08CC`, `$08CE` | Action Replay "99 Banana/Krem/DK Koins"; Archipelago client |
| Level being played | `$00D3` | Action Replay "Level Modifier" `7E00D3??`; Archipelago client |
| KONG letters of this level (bits 0-3) | `$0902` | Archipelago client |
| Bonus barrel flags (32 bytes) | `$59B2` | Archipelago client |
| DK coin flags (32 bytes) | `$59D2` | same |
| Level clear flags (32 bytes) | `$59F2` | same |

A level, DK coin or bonus with id `n` is bit `n & 7` of byte `n >> 3` in its table. The ids per level
(`levels.lua`) are the Archipelago world's. Stronghold Showdown's clear lives in the bonus table.

The Archipelago world is built on the USA 1.1 ROM; the pack also matches the USA 1.0 ROM, whose counters
the Action Replay codes (for "USA, Europe") confirm. If the level list doesn't follow your game on 1.0,
say so and the 1.0 checksum can be dropped.

Not shown: the banana count (the documented addresses disagree, and it is on the game's own screen
anyway), K. Rool Duel and Krocodile Kore (their level ids aren't documented).

Sources: [libretro-database: DKC2 Action Replay codes](https://github.com/libretro/libretro-database/blob/master/cht/Nintendo%20-%20Super%20Nintendo%20Entertainment%20System/Donkey%20Kong%20Country%202%20-%20Diddy's%20Kong%20Quest%20(USA,%20Europe)%20(Action%20Replay).cht),
[Archipelago DKC2 (TheLX5)](https://thelx5.github.io/dkc2/setup.html).
