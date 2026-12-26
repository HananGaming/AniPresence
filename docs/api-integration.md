# API Integration (AniList, MyAnimeList, Discord)

This document summarizes how AniPresence integrates with external services. Verify details against official documentation before implementation.

## Providers

| Service        | Protocol       | Base / endpoint                     | Docs |
| -------------- | -------------- | ----------------------------------- | ---- |
| AniList        | GraphQL (POST) | `https://graphql.anilist.co`         | https://docs.anilist.co/ |
| MyAnimeList    | REST (v2)      | `https://api.myanimelist.net/v2`     | https://myanimelist.net/apiconfig/references/api/v2 |
| Discord        | Rich Presence  | SDK-dependent                       | https://discord.com/developers/docs/rich-presence/how-to |

## AniList (GraphQL)

- Authenticate with OAuth; send `Authorization: Bearer <token>`.
- Use queries for search/metadata and mutations (`SaveMediaListEntry`) for progress updates.
- Handle GraphQL `errors` arrays even when HTTP status is 200.
- Respect rate limits; back off on HTTP 429.

Auth guide: https://docs.anilist.co/guide/auth/

## MyAnimeList (REST v2)

- OAuth 2.0 (authorization code + PKCE per official authorization docs).
- User-scoped requests use `Authorization: Bearer <token>`; some endpoints allow `X-MAL-CLIENT-ID`.
- Key endpoints:
  - `GET /anime?q=...` - search
  - `GET /anime/{anime_id}` - details
  - `GET /users/@me/animelist` - list
  - `PATCH /anime/{anime_id}/my_list_status` - update progress/status (form-encoded)
  - `DELETE /anime/{anime_id}/my_list_status` - remove entry
- Many fields are omitted unless requested with `fields=`.

Authorization docs: https://myanimelist.net/apiconfig/references/authorization

## OAuth and token storage

AniList/MAL login is brokered by the Cloudflare Worker in `worker/index.js`
(deployed as `anipresence` at https://anipresence.farseen.workers.dev/):
server-side authorization-code exchange with Worker secrets, HMAC-signed
state cookie, MAL PKCE `plain`, tokens returned to the app via the
`anipresence://` custom scheme. Provider redirect URIs are the Worker
callbacks. See `docs/cloudflare-worker.md` for secrets, deployment, and
the verified-App-Links upgrade path.

- Use the system browser / Custom Tabs, never an embedded WebView.
- Use `state` validation (CSRF) and PKCE where supported.
- Store tokens encrypted, backed by Android Keystore. Never in plain SharedPreferences, logs, or the repository.
- Refresh tokens single-flight (mutex) and re-authenticate on failure.
- Client IDs may live in local configuration; client secrets must not be embedded in the APK if avoidable.

## Sync strategy

- Local-first queue of sync intents (Room), coalesced per provider/media.
- Idempotent updates: never PATCH the same progress twice.
- Do not downgrade remote progress automatically; surface conflicts.
- Exponential backoff for transient errors (network, 429, 5xx); stop on 400/401.
- Offline: queue and replay via WorkManager with network constraints.

## Discord Rich Presence

Verified path (see `docs/implementation-plan.md` §2): the **Discord Social SDK (C++ standalone) ≥ 1.10**. On Android it can publish Rich Presence **without authentication** via RPC to the installed, signed-in Discord app — `SetApplicationId` + `UpdateRichPresence`, no `Connect()` and no stored Discord token. Authenticated account linking (`discord-APP_ID:/authorize/callback` deep link + PKCE) is an optional later fallback.

- https://docs.discord.com/developers/discord-social-sdk/core-concepts/mobile
- https://docs.discord.com/developers/discord-social-sdk/development-guides/setting-rich-presence

Never use user-token/self-bot automation - it violates Discord's terms and risks accounts. Never use the legacy GameSDK (deprecated/unmaintained).

Update presence only on meaningful state changes (debounce), clear it on stop/opt-out, and make the feature opt-in.

## Secrets

- Keep OAuth client secrets, tokens and signing keys out of git (`.gitignore` covers common cases).
- Provide configuration via local ignored files (e.g. `local.properties`, `secrets.properties`, environment variables).
- Rotate any credential that was ever committed or logged.
