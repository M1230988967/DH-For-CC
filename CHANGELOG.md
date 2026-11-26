# Distant Horizons For CubicChunks — 1.0.0 (Forge, Minecraft 1.12.2)

First standalone release of Distant Horizons For CubicChunks — a rewrite of Distant Horizons
3.3.5-dev's source code for Minecraft 1.12.2, extending it with CubicChunks/Terra++ support.
This is a full source-level rewrite (fork), not a plugin or add-on loaded on top of DH.

## What this is

Vanilla Distant Horizons does not work with CubicChunks: CC stores blocks in cubes, leaving
vanilla chunks as empty shells, and CC worlds are effectively infinitely tall while DH encodes
relative Y as a 16-bit value. This fork bridges the two so LODs generate and render correctly in
CC worlds.

## Compatibility

Works in all four combinations:

- No CubicChunks, no Terra++ — DH's native generator (unchanged)
- No CubicChunks, with Terra++ — DH's native generator
- CubicChunks, no Terra++ — CC cube reader fallback
- CubicChunks, Terra++ — direct elevation reading (the main target setup)

BSL v8.2.09 is the recommended shader pack; forward-rendered packs give the best LOD compatibility.

## Changes from vanilla Distant Horizons 3.3.5-dev

- **CubicChunks bridge**: CC-aware chunk wrapper, cube surface reader, and a fixed height window
  (y = 64..16384, span 16320) so DH's 16-bit Y encoding stays in range.
- **Terra++ LOD generator**: reads cached elevation data directly, no cube generation or chunk
  loading required; uses biome temperature for snow placement (no hardcoded biome names).
- **Snow**: white-topped LOD snow layers via DH's non-colliding-block tinting.
- **Generation**: LOD generation radius automatically follows the render radius, so raising the
  render distance no longer leaves ungenerated holes.
- **Robustness**: biome-wrapper fallback, height-value clamping, and safe drop-off handling keep
  columns from being written as empty (sky-blue holes).
- **Performance**: cached reflection handles, ThreadLocal cube/data caches, biome-wrapper caching,
  lower thread count and medium vertical quality by default.
- **OptiFine**: saves/restores GL state around LOD rendering; works with forward-rendered shaders.
- **Open-source cleanup**: no personal paths, no hardcoded terrain elevations, English comments,
  no CubicChunks/Terra++ classes bundled in the jar.

## Known limitations

- Very large render radii (e.g. 512+ chunks) need a lot of RAM; a 6 GB heap is the tested baseline.
- On Java 8, long sessions can hit native-memory exhaustion; restart the game (and machine) if
  a `hs_err_pid*.log` reports `malloc failed`.
- Shaders with many G-buffer attachments may not light LODs correctly; BSL is recommended.
- Some distant LOD holes can remain while data is still generating — they fill in as generation progresses.

## Install

1. Install Minecraft Forge 1.12.2 and OptiFine (HD U G5 pre1 or similar).
2. (Optional) Install CubicChunks and/or Terra++.
3. Put `Distant-Horizons-For-CubicChunks-1.0.0-Forge.jar` in `mods/`.
4. Start the game once to generate the config, then restart after changing `DistantHorizons.toml`.
