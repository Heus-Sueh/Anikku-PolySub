# Anikku — PolySub

Extensão torrent para o [Anikku](https://github.com/komikku-app/anikku) (compatível com forks Aniyomi `ext.libVersion` 14) focada nos lançamentos **MultiSub** do **Erai-raws**, já preparada para múltiplos uploaders MultiSub no Nyaa.si — tanto por configuração no próprio app quanto por código.

## Recursos

- **Reprodução MultiSub nativa**: usa o `TorrentServer` + `mpv` embutidos no Anikku (`tachiyomi.animeextension.torrent = 1`), preservando todas as faixas de legenda embutidas no MKV (PT-BR, EN, ES, FR, etc.).
- **Erai-raws ativo por padrão**: consulta `nyaa.si` (`u=Erai-raws`) e filtra apenas lançamentos marcados com `[MultiSub]` / `[Multiple Subtitle]`.
- **Suporte pronto para outros uploaders MultiSub**:
  - Perfis pré-cadastrados (ativáveis nas configurações da extensão): **Erai-raws** (ativo por padrão), **ToonsHub**, **VARYG**, **DKB**, **Judas** e **Trix**.
  - **Uploaders customizados** direto nas configurações da extensão (sem recompilar):
    - `user:NomeDoUsuarioNyaa` (busca por usuário `&u=`)
    - `tag:[GrupoMultiSub]` (busca por tag na query `&q=`)
    - `Nome Amigável=tag:[Grupo]` ou `Nome Amigável=user:Usuario`
- **Catálogo AniList + Nyaa**:
  - **Popular**: em alta no AniList (com capa, sinopse, gêneros, estúdio e status).
  - **Recentes (Latest)**: feed ao vivo dos lançamentos MultiSub dos uploaders ativos, enriquecido com metadados do AniList.
  - **Busca**: modo `AniList + Nyaa` (padrão) ou `Nyaa Direto` nos filtros de busca.
- **Agrupamento inteligente de episódios**: agrupa múltiplas resoluções (`1080p HEVC`, `1080p AVC`, `720p`, `480p`) e múltiplos uploaders no mesmo episódio, ordenando pela preferência configurada e maior número de seeders.

## Instalação no Android (Anikku)

1. Baixe o `.apk` mais recente em **[Releases](https://github.com/Heus-Sueh/Anikku-PolySub/releases)** e instale no Android.
2. Abra o **Anikku** → aba **Navegar (Browse)** → **Extensões**.
3. Localize **PolySub** e toque em **Confiar (Trust)** (necessário uma única vez para extensões instaladas manualmente).
4. Para ativar outros uploaders MultiSub ou ajustar resolução/codec preferidos, abra as configurações da extensão em **Fontes → PolySub → engrenagem**.

## Como adicionar novos uploaders por código

Em `app/src/main/kotlin/eu/kanade/tachiyomi/animeextension/all/polysub/uploader/UploaderProfile.kt`, adicione um `UploaderProfile` em `UploaderRegistry.builtInProfiles`:

```kotlin
val MEU_UPLOADER = UploaderProfile(
    id = "meu-uploader",
    displayName = "MeuUploader",
    enabledByDefault = false,
    lookupMode = NyaaLookupMode.BY_USER, // ou BY_TAG_QUERY
    nyaaUser = "MeuUploader",            // ou queryPrefix = "[MeuUploader]"
    preferEnglishTitle = false,
    releaseGroupPatterns = listOf(Regex("""(?i)\[\s*meu[-_]?uploader\s*]""")),
)
```

## CI e Releases

- **CI (`.github/workflows/ci.yml`)**: roda testes unitários e gera o APK em todo push/PR para `main`.
- **Release (`.github/workflows/release.yml`)**: ao criar uma tag `v*` (ex.: `git tag v14.1 && git push origin v14.1`) ou disparar manualmente pelo GitHub Actions (`workflow_dispatch`), executa os testes, compila o APK, gera `checksums.sha256` e publica automaticamente nos **GitHub Releases**.
- **Assinatura de release (opcional)**: para assinar os APKs com sua própria keystore (em vez da chave debug padrão), configure os secrets no repositório:
  - `KEYSTORE_BASE64` (conteúdo da `.jks` em base64)
  - `KEY_STORE_PASSWORD`
  - `KEY_ALIAS`
  - `KEY_PASSWORD`

## Build local e Testes

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```
