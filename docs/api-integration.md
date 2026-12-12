# API Integration (AniList, MyAnimeList, Discord)

This document summarizes how AniPresence integrates with external services. Verify details against official documentation before implementation.

## Providers

| Service        | Protocol       | Base / endpoint                     | Docs |
| -------------- | -------------- | ----------------------------------- | ---- |
| AniList        | GraphQL (POST) | `https://graphql.anilist.co`         | https://docs.anilist.co/ |
| MyAnimeList    | REST (v2)      | `https://api.myanimelist.net/v2`     | https://myanimelist.net/apiconfig/references/api/v2 |
| Discord        | Rich Presence  | SDK-dependent                       | https://discord.com/developers/docs/rich-presence/how-to |

## AniList (GraphQL)

- Authentication uses the **implicit grant** (the correct flow for a mobile app that cannot keep a client secret): `https://anilist.co/api/v2/oauth/authorize?client_id=...&response_type=token`. The access token arrives in the redirect fragment (`anipresence://oauth/anilist#access_token=...`) and is valid for about one year; AniList does not issue refresh tokens.
- Send `Authorization: Bearer <token>` for authenticated queries and mutations.
- Queries: search/media metadata and `Viewer`; mutation: `SaveMediaListEntry` for progress updates.
- Handle GraphQL `errors` arrays even when HTTP status is 200.
- Respect rate limits; back off on HTTP 429.

Registered redirect URI must be exactly `anipresence://oauth/anilist`.

Auth guide: https://docs.anilist.co/guide/auth/

## MyAnimeList (REST v2)

- OAuth 2.0 authorization code + PKCE. MAL currently supports only `code_challenge_method=plain`.
- Registered redirect URI must be exactly `anipresence://oauth/mal`.
- User-scoped requests use `Authorization: Bearer <token>`; some endpoints allow `X-MAL-CLIENT-ID`.
- Access tokens last about an hour; refresh tokens about a month. Refresh is single-flight and happens before expiry (see `AuthRepository`).
- Key endpoints:
  - `GET /anime?q=...` - search
  - `GET /anime/{anime_id}` - details
  - `GET /users/@me` - profile
  - `PATCH /anime/{anime_id}/my_list_status` - update progress/status (form-encoded)
  - `DELETE /anime/{anime_id}/my_list_status` - remove entry
- Many fields are omitted unless requested with `fields=`.

Authorization docs: https://myanimelist.net/apiconfig/references/authorization

## OAuth and token storage

- The system browser is opened with `Intent.ACTION_VIEW`; there is no embedded WebView.
- AniPresence validates `state` for MAL and uses PKCE (`plain`, as required by MAL).
- Tokens are encrypted with an AES-GCM key held by the Android Keystore (`SecureTokenStore`) and never written in plain text, logged or committed.
- Refresh tokens are refreshed under a mutex and cleared when the provider rejects them.
- OAuth client IDs are entered in the app (they are public identifiers). Client secrets are never embedded in the APK.

## Sync strategy

- Local-first queue of sync intents persisted in Preferences DataStore (no Room/WorkManager dependency), coalesced per provider/media and keeping the highest episode.
- Rust decides whether an update is a real change (monotonic progress, dedupe, optional auto-complete) before anything is sent.
- Do not downgrade remote progress automatically.
- Transient errors (network, 429, 5xx) keep the entry queued with attempt counts; auth errors stop the provider until reconnection.
- Offline: the queue survives process death and is replayed on the next sync trigger. There is no guaranteed background scheduler yet.

## Discord Rich Presence

Official Rich Presence is documented for the Discord Social SDK and the Embedded App SDK. On stock Android the Discord app exposes no IPC socket, so a third-party app cannot set Rich Presence without the Social SDK (a native library distributed by Discord with an application ID). AniPresence therefore:

- generates presence content in Rust (`presence` module) and previews it in the UI;
- implements the Discord IPC protocol primitives and an Android local-socket transport (`discord` module, `DiscordIpcClient`) that works only when a Discord IPC endpoint is reachable (for example through a companion setup);
- never automates a user account or uses a user token.

References:

- https://discord.com/developers/docs/rich-presence/how-to
- https://docs.discord.com/developers/discord-social-sdk/development-guides/setting-rich-presence

Presence updates only happen on meaningful state changes, are cleared on stop/opt-out, and are opt-in.

## Secrets

- Keep OAuth client secrets, tokens and signing keys out of git (`.gitignore` covers common cases).
- Provide configuration via local ignored files (e.g. `local.properties`, `secrets.properties`, environment variables).
- Rotate any credential that was ever committed or logged.
