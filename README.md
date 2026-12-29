# Anikku — PolySub

Multi-provider torrent extension for [Anikku](https://github.com/komikku-app/anikku) (compatible with Aniyomi forks on `ext.libVersion` 14) focused on **MultiSub** anime releases — aggregating **Nyaa.si**, **nekoBT**, **TokyoTosho**, and **SeaDex** with automatic canonical `infoHash` deduplication.

## Supported Providers

| Provider | Default | Highlights |
|---|---|---|
| **Nyaa.si** | Enabled | Multi-uploader catalog with **16 built-in MultiSub groups** (`Erai-raws`, `ToonsHub`, `VARYG`, `DKB`, `Judas`, `Trix`, `Anime Time`, `Feibanyama`, `anon`, `Unfucked`, `Kotobuki`, `Kekkan`, `Anitsu`, `IceBlue`, `LostYears`, `Ari-M`) + custom uploaders, RSS + HTML pagination |
| **nekoBT** | Enabled | Open JSON API with structured subtitle/audio metadata (`sub_lang`, `fsub_lang`, `audio_lang`), subtitle language filter (`MultiSub`, `PT-BR`, `EN`, `ES`, `Any`), **MTL** exclusion, and **Hardsub** exclusion |
| **TokyoTosho** | Optional | Independent RSS mirror/fallback for MultiSub releases (normalizes 32-char Base32 `btih` hashes to 40-char Hex for exact deduplication) |
| **SeaDex** | Optional | Curated best-quality releases (Blu-ray / Dual-Audio) queried directly by **AniList ID**, expanding multi-file packs with Anikku-compatible `&index=N` playback |

## Key Features

- **Canonical `infoHash` Deduplication & Merging:** normalizes Hex (Nyaa, nekoBT, SeaDex) and Base32 (TokyoTosho) hashes to 40-char lowercase Hex. Duplicates across providers collapse into a single stream (e.g., `[Nyaa+nekoBT · Erai-raws] 1080p HEVC CR MultiSub(PT-BR+15) • 431.0 MiB • S:157`) combining the highest seeder count, structured subtitle languages, `.torrent` link, and magnet trackers.
- **Exclude Erai-raws Filter:** single switch in extension settings (and checkbox in search filters) removes Erai-raws releases across **all** providers (`Nyaa`, `nekoBT`, `TokyoTosho`, `SeaDex`) and automatically falls back to `ToonsHub`, `Judas`, `VARYG`, and `Unfucked` if no other Nyaa uploader is enabled.
- **Parallel Execution & TTL Caching:** queries active providers and uploaders concurrently with an `8s` per-request timeout and error isolation, backed by an in-memory LRU + TTL cache (`24h` for AniList title lookups, `6h` for SeaDex, `3 min` for torrent feeds).
- **Faster Startup & Seeder Health Ranking:** defaults to **Hybrid** link mode (prefers direct `.torrent` files when available to skip magnet `WaitForMetadata` delays, falling back to `magnet:` with trackers and `&index=N`), and ranks healthy swarms (`>= 5` seeders) ahead of near-dead torrents (`1–4` seeders).
- **Custom MultiSub Uploaders:** add any Nyaa user or release group in settings without rebuilding:
  - `user:NyaaUsername`
  - `tag:[GroupTag]`
  - `Display Name=tag:[GroupTag]`

## Installation (Android / Anikku)

1. Download the latest `.apk` from **[GitHub Releases](https://github.com/Heus-Sueh/Anikku-PolySub/releases)** and install it on Android.
2. Open **Anikku → Browse → Extensions → PolySub → Trust**.
3. Open **Sources → PolySub → Settings (gear icon)** to configure:
   - Active torrent providers (`Nyaa.si`, `nekoBT`, `TokyoTosho`, `SeaDex`)
   - nekoBT subtitle language filter (`MultiSub`, `PT-BR`, `EN`, `ES`, `Any`) + MTL / Hardsub exclusion
   - Active Nyaa MultiSub uploaders, custom uploaders, and **Exclude Erai-raws releases**
   - Preferred resolution (`1080p` / `720p` / `480p` / `2160p`), codec (`HEVC` / `AVC` / `AV1` / `Any`), and link type (`Hybrid` / `Magnet` / `.torrent`)

## Development, Testing & Release

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

The signed release APK is output to `app/build/outputs/apk/release/`. Pushing a `v*` tag triggers [release.yml](.github/workflows/release.yml) to test, build, generate `checksums.sha256`, and publish a GitHub Release automatically.
