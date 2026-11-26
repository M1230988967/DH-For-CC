# Contributing

Thanks for your interest in Distant Horizons For CubicChunks.

This is a community fork focused on **Minecraft 1.12.2 + Forge + CubicChunks**.
Please keep changes scoped to that target.

## Before opening a pull request

- Open an issue first for anything larger than a small fix.
- Do not commit build output, generated jars, `libs/*.jar`, `localrepo/*.jar`, or
  machine-specific paths.
- Keep code comments and documentation in **English**.
- Test with Minecraft 1.12.2 and Forge 14.23.5.2864; if possible also test with
  CubicChunks and Terra++ installed.

## Building

Requirements:

- JDK 25
- `CubicChunks-1.12.2-0.0.1271.0-SNAPSHOT-all.jar` in `libs/` (compile-only
  dependency, not redistributed)

```bash
# Windows
gradlew.bat --no-daemon -PmcVer=1.12.2 :forge112:build

# Linux / macOS
./gradlew --no-daemon -PmcVer=1.12.2 :forge112:build
```

The jar is written to `forge112/build/libs/`.

## License

By contributing you agree that your changes are released under the
**GNU Lesser General Public License v3.0 (LGPL-3.0)**, the same license as the
upstream Distant Horizons project. See `LICENSE` and `DISCLAIMER.md`.
