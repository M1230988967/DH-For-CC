# Distant Horizons For CubicChunks

A community fork of [Distant Horizons](https://www.distanthorizons.com/) that makes its
Level-of-Detail (LOD) renderer work in **Minecraft 1.12.2 + CubicChunks**, optionally with
**Terra++** terrain.

> **Unofficial fork.** This project is not affiliated with, endorsed by, or supported by the
> Distant Horizons team, Mojang, CubicChunks, or Terra++. Please read
> [DISCLAIMER.md](DISCLAIMER.md) before using or redistributing it.

---

## Why this fork exists

Vanilla Distant Horizons and CubicChunks are fundamentally incompatible:

- CubicChunks stores blocks in **cubes**, leaving vanilla chunks as empty shells, so DH's
  chunk-based data source reads nothing.
- CubicChunks worlds are effectively **infinitely tall**, while DH encodes relative Y as a
  16-bit value, so vanilla DH cannot address the whole height range.

This fork bridges the two with a CubicChunks-aware chunk wrapper, a fixed height window, and a
Terra++-backed LOD generator. LODs generate and render correctly even in very tall terrain
(well above Y = 4000).

## Features

- **CubicChunks bridge** — a CC-aware world/chunk wrapper so DH can read cube-based worlds.
- **Terra++ LOD generator** — reads Terra++'s cached elevation data directly; no cube
  generation or chunk loading is required for far-away LODs.
- **Huge vertical range** — a fixed height window (Y 64–16384, span 16320) keeps DH's 16-bit
  relative Y encoding valid.
- **Snow** — white-topped LOD snow using DH's non-colliding-block tinting, driven by biome
  temperature (no hardcoded biome names).
- **No holes from missing columns** — biome-wrapper and height-value fallbacks keep every
  column written.
- **Generation follows render distance** — the LOD generation radius scales with the render
  radius, so increasing view distance does not leave ungenerated gaps.
- **Performance work** — cached reflection handles, per-thread caches, biome-wrapper caching,
  and a dedicated hot-path fix for biome temperature lookups.
- **OptiFine-friendly** — saves and restores GL state around LOD rendering and works with
  forward-rendered shader packs.

## Compatibility

| Component | Version |
|---|---|
| Minecraft | 1.12.2 |
| Forge | 14.23.5.2864 |
| OptiFine | HD U G5 pre1 (optional, recommended for shaders) |
| CubicChunks | 0.0.1271.0-SNAPSHOT or newer (optional) |
| Terra++ | 1.1.0.619 or newer (optional) |
| Recommended shaders | BSL v8.2.09 |

All four combinations work: no CC / CC, and no Terra++ / Terra++.

## Installation

1. Install Minecraft **1.12.2** with **Forge 14.23.5.2864**.
2. (Optional) Install OptiFine, CubicChunks, CubicWorldGen, and/or Terra++.
3. Drop `Distant-Horizons-For-CubicChunks-1.0.0-Forge.jar` into `.minecraft/mods/`.
4. Launch the game once to create `config/DistantHorizons.toml`, then restart after editing it.

### Configuration notes

- A large render radius (e.g. hundreds of chunks) needs a large Java heap. **6 GB** is the
  tested baseline; 4 GB is the minimum for small radii.
- `maxHorizontalResolution = "BLOCK"` gives the sharpest LODs but uses the most memory. Raise
  it to `TWO_BLOCKS` or `FOUR_BLOCKS` if memory is tight.
- `horizontalQuality` and `verticalQuality` control the LOD drop-off curve and vertical
  detail; `MEDIUM` is a good balance.
- Changing the config while the game is running has no effect until the next launch.

## Building from source

Requirements:

- **JDK 25** (the project uses Manifold and a modern Gradle toolchain)
- Git
- `CubicChunks-1.12.2-0.0.1271.0-SNAPSHOT-all.jar` placed in `libs/` (compile-only
  dependency; not redistributed with this repository)

```bash
git clone https://github.com/M1230988967/DH-For-CC.git
cd DH-For-CC

# Windows
gradlew.bat --no-daemon -PmcVer=1.12.2 :forge112:build

# Linux / macOS
./gradlew --no-daemon -PmcVer=1.12.2 :forge112:build
```

The output jar is written to:

```
forge112/build/libs/DistantHorizons-forge112-<version>-1.12.2.jar
```

Notes:

- If Gradle runs out of memory, pass `-Dorg.gradle.jvmargs=-Xmx4g` (or more).
- Building while Minecraft is running can crash the Gradle daemon; close the game first.

## Known limitations

- Very large render radii are memory-hungry. A 6 GB heap is the tested baseline.
- On Java 8, very long sessions can exhaust native memory; restart the game if an
  `hs_err_pid*.log` reports `malloc failed`.
- Shader packs with many G-buffer attachments may not light LODs correctly. BSL is
  recommended.
- Distant LOD gaps can appear while terrain data is still being generated; they fill in as
  generation progresses.

## Reporting issues

Open an issue in **this** repository and include:

- Minecraft, Forge, OptiFine, CubicChunks, and Terra++ versions
- `logs/latest.log`
- your `config/DistantHorizons.toml`
- a screenshot of the problem

Please do **not** report fork-specific bugs to the upstream Distant Horizons, CubicChunks, or
Terra++ trackers.

## License

This project is a fork of Distant Horizons and is distributed under the
**GNU Lesser General Public License v3.0 (LGPL-3.0)**.

- `LICENSE.LESSER.txt` — LGPL-3.0
- `LICENSE.txt` — GPL-3.0 (referenced by the LGPL)
- `LICENSE-LOGOS.txt` — logo license (CC BY-SA 4.0, © 2024 Pankakes)

Modifications in this fork are released under the same LGPL-3.0 license. If you redistribute a
compiled jar, you must also make the corresponding source code (including your changes)
available under the LGPL-3.0.

See [DISCLAIMER.md](DISCLAIMER.md) for the full disclaimer, trademark notice, and
no-warranty statement.

## Credits

- **Distant Horizons** — James Seibel and the Distant Horizons contributors
  ([source](https://gitlab.com/distant-horizons-team/distant-horizons))
- **CubicChunks** and **CubicWorldGen** — Barteks2x and contributors
- **Terra++** — the Terra++ contributors
- **OptiFine** — sp614x
- **BSL Shaders** — CaptTatsu

---

## 中文简介

这是一个**非官方社区分支**，让 Distant Horizons 的远景 LOD 能在
**Minecraft 1.12.2 + CubicChunks（可选 Terra++）** 下正常工作。

- 支持超高地形（Y 4000 以上），修复了原版 DH 与 CubicChunks 的根本不兼容问题。
- 直接读取 Terra++ 的缓存高程数据生成远景，不需要加载远处区块。
- 雪地使用 DH 原生的“白色顶面”方式渲染，不依赖硬编码群系名。
- 使用前请务必阅读 [DISCLAIMER.md](DISCLAIMER.md)：本项目与官方团队无关，按
  LGPL-3.0 发布，不附带任何担保。
