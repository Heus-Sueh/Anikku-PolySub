# Anikku — PolySub

Extensão torrent **multi-provider** para o [Anikku](https://github.com/komikku-app/anikku) (compatível com forks Aniyomi `ext.libVersion` 14) focada em lançamentos **MultiSub** — começando com **Erai-raws** e integrando **Nyaa.si**, **nekoBT**, **TokyoTosho** e **SeaDex** com deduplicação automática por `infoHash`.

## Providers suportados

| Provider | Padrão | Recursos |
|---|---|---|
| **Nyaa.si** | Ativo | Multi-uploader (`Erai-raws` ativo por padrão + `ToonsHub`, `VARYG`, `DKB`, `Judas`, `Trix` e uploaders customizados), RSS + paginação HTML |
| **nekoBT** | Ativo | API JSON aberta com metadados estruturados de legendas (`sub_lang` ex.: `pt-br`, `en`, `es-419`), filtro de idioma, exclusão de **MTL** (tradução por máquina) e exclusão de **Hardsub** |
| **TokyoTosho** | Opcional | Espelho/fallback RSS aberto para MultiSub (normaliza hashes Base32 → Hex para deduplicar com Nyaa/nekoBT) |
| **SeaDex** | Opcional | Curadoria de melhor qualidade (Blu-ray / Dual-Audio) consultada direto pelo **AniList ID**, com suporte a episódios individuais dentro de packs via `&index=N` |

## Deduplicação inteligente por `infoHash`

Todos os hashes (40-char Hex do Nyaa/nekoBT/SeaDex e 32-char Base32 do TokyoTosho) são normalizados para Hex canônico. Quando o mesmo torrent aparece em mais de um provider:
- É exibido uma única vez no player (ex.: `[Nyaa+nekoBT · Erai-raws] 1080p HEVC CR MultiSub(PT-BR+15) • 431.0 MiB • S:157`).
- Combina automaticamente os melhores metadados: maior número de seeders, idiomas de legenda estruturados do nekoBT, link `.torrent` do Nyaa e trackers do magnet.

## Instalação no Android (Anikku)

1. Baixe o `.apk` mais recente em **[Releases](https://github.com/Heus-Sueh/Anikku-PolySub/releases)** e instale no Android.
2. Abra o **Anikku** → **Navegar (Browse)** → **Extensões** → **PolySub** → **Confiar (Trust)**.
3. Em **Fontes → PolySub → engrenagem**, configure:
   - **Providers de torrent ativos** (`Nyaa.si`, `nekoBT`, `TokyoTosho`, `SeaDex`)
   - **Filtro de idioma de legenda (nekoBT)** (`MultiSub`, `PT-BR`, `EN`, `ES`, `Qualquer`)
   - **Excluir MTL** e **Excluir Hardsubs**
   - **Uploaders MultiSub do Nyaa** + **Uploaders customizados** (`user:...` / `tag:...`)
   - Resolução e codec preferidos (`1080p`/`720p`/`480p`/`2160p`, `HEVC`/`AVC`/`AV1`)

## Build e Testes

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```
