# MyAnimeList Catalogue for Aniyomi

A metadata-only anime catalogue source intended for Aniyomi. It searches MyAnimeList's public anime pages and returns MAL entries as Aniyomi anime records so the user can add them to the local Aniyomi library.

## Scope

- Anime only.
- Search MyAnimeList anime catalogue.
- Browse top anime.
- Fetch title, cover, synopsis, and genres.
- No MAL account login or list synchronization.
- No episodes, streaming, or video hosters.
- No manga support.

## Build

The GitHub Actions workflow `Build MAL Catalogue APK` checks out the Yuzono extension build system, copies this source module into it, and attempts to build a release APK. Run it from the repository's **Actions** tab using **Run workflow**. The APK is published as a workflow artifact if the build succeeds.

## Compatibility note

This initial implementation targets the extensions-lib v16 `AniSource` API, rather than claiming a tested v17 binary. Aniyomi 0.18.2.1 advertises support for extensions-lib v17; acceptance of a v16 extension on the user's installed Aniyomi 0.18.2.1 must still be confirmed by the CI build and installation test.

## Important status

This is an initial development implementation, not a tested release. MyAnimeList can change its HTML, block automated requests, or rate-limit clients. The HTML selectors and the build workflow must be validated by a successful GitHub Actions run and an actual installation test before use.
