# AniPresence Cloudflare Worker (OAuth broker)

`worker/index.js` is a standalone Cloudflare Worker (no dependencies, no
bindings, stateless) that runs the AniList and MyAnimeList OAuth
authorization-code flows server-side, so **client secrets never ship in the
APK**. It is deployed as its own Worker named `anipresence` and is entirely
separate from the AniStreamTV Worker — no AniStreamTV routes or config are
touched.

- **Base URL:** https://anipresence.farseen.workers.dev/
- **Config:** `wrangler.jsonc` (repo root) — `name: anipresence`, `main: worker/index.js`
- **Source:** `worker/index.js`

## Routes

| Route | Purpose |
| --- | --- |
| `GET /` | Landing page with Connect buttons |
| `GET /auth/anilist/start` | Legacy: sets signed state cookie, redirects to AniList authorize (app now uses implicit grant directly) |
| `GET /auth/anilist/callback` | Legacy code exchange (AniList 403s Cloudflare egress — see note below) |
| `GET /auth/mal/start` | Same, plus MAL PKCE (`plain`) challenge |
| `GET /auth/mal/callback` | Same, verifies `code_verifier` in the exchange |
| `GET /healthz` | JSON: which providers are configured (booleans only) |
| `GET /.well-known/assetlinks.json` | Digital Asset Links for verified App Links (when configured) |

Failures (provider `error`, user denial/cancellation, expired state,
exchange errors) render an explanation page with **Try again** and
**Back to AniPresence** (`anipresence://auth-error`) actions.

## Register these exact redirect URIs with each provider

- **AniList** app (https://anilist.co/settings/developer):
  `anipresence://anilist-auth`
- **MyAnimeList** app (https://myanimelist.net/apiconfig):
  `https://anipresence.farseen.workers.dev/auth/mal/callback`

Create a *new* AniList/MAL application for AniPresence with these redirect
URIs (do not reuse AniStreamTV's client — its redirect URI is its own).

> **Why AniList differs:** AniList returns HTTP 403 to authorization-code
> exchange requests from Cloudflare egress (verified live; direct requests
> succeed). AniList's official mobile flow is the implicit grant, so the
> app opens AniList's authorize URL directly with
> `response_type=token&redirect_uri=anipresence://anilist-auth` and parses
> the token from the redirect fragment — no client secret anywhere. The
> Worker's `/auth/anilist/*` routes remain only as a legacy fallback.
> MyAnimeList does not block Cloudflare egress, so MAL stays on the
> Worker broker below.

## Secrets and settings

Set with `wrangler secret put <NAME>` (never commit values):

Client IDs are **public identifiers** (they appear in authorize URLs), so
they are committed as plain `vars` in `wrangler.jsonc` (`ANILIST_CLIENT_ID`,
`MAL_CLIENT_ID`) and mirrored as GitHub repo *variables*. Do not set them
only in the Cloudflare dashboard: variables that are not in
`wrangler.jsonc` are **wiped on every Git deploy**.

| Name | Required | What it is |
| --- | --- | --- |
| `ANILIST_CLIENT_SECRET` | yes* | AniList app client secret (Worker secret). *No longer needed for the app's AniList login (implicit grant); still used as the state-signing fallback when `OAUTH_SIGNING_SECRET` is unset |
| `OAUTH_SIGNING_SECRET` | recommended | Random ≥32-byte HMAC key for the state cookie (`openssl rand -hex 32`). If unset, the Worker falls back to `ANILIST_CLIENT_SECRET` for signing so auth keeps working with one secret |
| `MAL_CLIENT_SECRET` | optional | MyAnimeList app client secret (64 bytes) — only needed if your MAL app type issued one; MAL's PKCE public-client exchange works without it, and the Worker sends it when set |
| `ASSETLINK_CERT_SHA256` | optional var | Release signing-cert SHA-256 fingerprint (enables verified App Links, below) |

Generate the signing secret once and store it only in Cloudflare (and your
password manager). Rotating it invalidates in-flight logins (10-minute
window) — harmless.

## Deploy

Via Cloudflare Workers Builds (Git-connected to this repo) the build runs
`wrangler deploy` using the root `wrangler.jsonc`. Manually:

```bash
npm install -g wrangler   # or use npx wrangler
wrangler login
wrangler secret put ANILIST_CLIENT_ID
wrangler secret put ANILIST_CLIENT_SECRET
wrangler secret put MAL_CLIENT_ID
wrangler secret put MAL_CLIENT_SECRET
wrangler secret put OAUTH_SIGNING_SECRET   # openssl rand -hex 32
wrangler deploy
curl https://anipresence.farseen.workers.dev/healthz
```

## How the flow works

1. The app's **Connect** button opens
   `https://anipresence.farseen.workers.dev/auth/<provider>/start` in the
   system browser.
2. The Worker mints a nonce (and, for MAL, a PKCE verifier), stores them in
   an HMAC-signed, `HttpOnly; Secure; SameSite=Lax` cookie
   (`ap_oauth_<provider>`, 10-minute expiry), and redirects to the
   provider authorize URL with `response_type=code`, the exact registered
   `redirect_uri`, `state=<nonce>` (and `code_challenge` +
   `code_challenge_method=plain` for MAL).
3. The provider redirects to `/auth/<provider>/callback?code=…&state=…`.
   The Worker verifies the cookie signature/expiry, checks the provider
   and that any echoed `state` matches the nonce, then exchanges the code:
   - AniList: not used by the app anymore (see the 403 note above) —
     implicit grant in-app instead. The legacy Worker exchange remains
     for reference.
   - MAL: `POST https://myanimelist.net/v1/oauth2/token` (form:
     `grant_type`, `client_id`, `client_secret`, `code`, `redirect_uri`,
     `code_verifier`).
4. The Worker renders a short "Connected" page that redirects to the app:
   `anipresence://anilist-auth#access_token=…` /
   `anipresence://mal-auth#access_token=…&refresh_token=…&expires_in=…`.
   Tokens travel in the URL **fragment**, which browsers never send to a
   server. The app stores them in the Android Keystore (AES-GCM) — never
   in plain preferences or logs.

Security notes: authorization codes are single-use and the state cookie
binds the exchange to the browser that started it; the PKCE verifier never
leaves the signed cookie; all auth responses are `no-store` with a strict
CSP; error pages escape provider-supplied text.

## Returning to the app: custom scheme today, App Links upgrade path

Today the return uses the custom scheme (`anipresence://anilist-auth`,
`anipresence://mal-auth`, `anipresence://auth-error`), which works with
any signing key. To upgrade to **verified Android App Links**:

1. Get your release signing cert fingerprint:
   `keytool -list -v -keystore release.jks -alias <alias>` → SHA-256.
2. Set the Worker var `ASSETLINK_CERT_SHA256` to it (comma-separated for
   multiple certs) and redeploy; verify
   `curl https://anipresence.farseen.workers.dev/.well-known/assetlinks.json`.
3. In `AndroidManifest.xml`, add to `MainActivity` an
   `android:autoVerify="true"` intent-filter with
   `android:scheme="https"`, `android:host="anipresence.farseen.workers.dev"`,
   `android:pathPrefix="/auth/"` (keep the custom-scheme filters as
   fallback during rollout).
4. Install the release build on a device and confirm
   `adb shell pm get-app-links com.anipresence` shows the host verified.

## Local development

```bash
cp worker/index.js /tmp/check.mjs && node --check /tmp/check.mjs   # syntax
npx wrangler dev                                                    # local run
```

## Troubleshooting

- **"Missing Worker secret(s)" page** — set the named secrets (above) and
  redeploy (`wrangler deploy`).
- **Values set in the dashboard keep vanishing** — plain *variables* set in
  the dashboard are removed by Git deploys unless they also exist in
  `wrangler.jsonc` `vars`. Client IDs therefore live in `wrangler.jsonc`;
  keep true secrets as type **Secret** (not Variable) so deploys leave
  them alone. `/healthz` lists exactly which names are currently missing.
- **"Session expired" on callback** — the state cookie is per-browser and
  lives 10 minutes; start the login again in the same browser.
- **Provider rejects redirect_uri** — the URI in the provider app settings
  must be byte-identical to the URLs listed at the top of this doc.
- **MAL token exchange fails after approval** — confirm the MAL app uses
  the Worker callback URI and that `MAL_CLIENT_SECRET` matches the app.
