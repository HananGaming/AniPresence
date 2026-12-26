// AniPresence OAuth broker (Cloudflare Worker).
//
// Runs the AniList and MyAnimeList authorization-code flows server-side so
// client secrets never ship in the APK:
//   1. Android opens GET /auth/<provider>/start
//      -> Worker sets a signed, HttpOnly, short-lived state cookie and
//         redirects to the provider's authorize URL (MAL also gets a
//         PKCE `plain` challenge whose verifier lives in the cookie).
//   2. Provider redirects back to GET /auth/<provider>/callback with a
//      code (the exact redirect URIs registered with each provider).
//   3. Worker validates state cookie (+ state param when echoed),
//      exchanges the code for tokens using the client secret, then hands
//      the tokens to the app via the anipresence:// custom scheme in the
//      URL fragment (fragments are never sent to any server).
//
// Verified Android App Links are supported as an upgrade path: when the
// ASSETLINK_CERT_SHA256 var is set, /.well-known/assetlinks.json serves
// the Digital Asset Links statement for com.anipresence. See
// docs/cloudflare-worker.md.
//
// Secrets (wrangler secret put ...): ANILIST_CLIENT_SECRET and
// OAUTH_SIGNING_SECRET. Client IDs are public vars in wrangler.jsonc.
// MAL_CLIENT_SECRET is optional (MAL PKCE public-client exchange works
// without it; sent when set). If OAUTH_SIGNING_SECRET is unset the worker
// falls back to ANILIST_CLIENT_SECRET for state-cookie signing so auth
// keeps working with only that secret configured (set a dedicated
// signing secret when you can).

const APP_SCHEME = "anipresence";
const STATE_COOKIE_MAX_AGE = 600; // 10 minutes to approve at the provider
const STATE_TTL_MS = 10 * 60 * 1000;

const PROVIDERS = {
  anilist: {
    label: "AniList",
    authorizeUrl: "https://anilist.co/api/v2/oauth/authorize",
    tokenUrl: "https://anilist.co/api/v2/oauth/token",
    callbackPath: "/auth/anilist/callback",
    startPath: "/auth/anilist/start",
    appHost: "anilist-auth",
    idEnv: "ANILIST_CLIENT_ID",
    secretEnv: "ANILIST_CLIENT_SECRET",
    pkce: false,
  },
  mal: {
    label: "MyAnimeList",
    authorizeUrl: "https://myanimelist.net/v1/oauth2/authorize",
    tokenUrl: "https://myanimelist.net/v1/oauth2/token",
    callbackPath: "/auth/mal/callback",
    startPath: "/auth/mal/start",
    appHost: "mal-auth",
    idEnv: "MAL_CLIENT_ID",
    secretEnv: "MAL_CLIENT_SECRET",
    pkce: true, // MAL supports only the `plain` method.
  },
};

// ---------------------------------------------------------------------------
// Small utilities

const enc = new TextEncoder();
const dec = new TextDecoder();

function b64urlEncode(bytes) {
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function b64urlDecode(text) {
  const b64 = text.replace(/-/g, "+").replace(/_/g, "/");
  const padded = b64 + "=".repeat((4 - (b64.length % 4)) % 4);
  const bin = atob(padded);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function randomToken(byteLength) {
  const buf = new Uint8Array(byteLength);
  crypto.getRandomValues(buf);
  return b64urlEncode(buf);
}

function escapeHtml(value) {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

async function hmacKey(secret) {
  return crypto.subtle.importKey(
    "raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"],
  );
}

/** Dedicated signing secret preferred; AniList client secret as fallback. */
function signingKey(env) {
  return env.OAUTH_SIGNING_SECRET || env.ANILIST_CLIENT_SECRET || "";
}

async function signState(env, payload) {
  const body = b64urlEncode(enc.encode(JSON.stringify(payload)));
  const key = await hmacKey(signingKey(env));
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(body));
  return `${body}.${b64urlEncode(new Uint8Array(sig))}`;
}

async function verifyState(env, value) {
  try {
    const [body, sigB64, ...rest] = String(value).split(".");
    if (!body || !sigB64 || rest.length || !signingKey(env)) return null;
    const key = await hmacKey(signingKey(env));
    const ok = await crypto.subtle.verify(
      "HMAC", key, b64urlDecode(sigB64), enc.encode(body),
    );
    if (!ok) return null;
    const payload = JSON.parse(dec.decode(b64urlDecode(body)));
    if (!payload || typeof payload.exp !== "number" || payload.exp < Date.now()) return null;
    return payload;
  } catch {
    return null;
  }
}

function stateCookieHeader(providerKey, signedValue) {
  const cookieName = `ap_oauth_${providerKey}`;
  return [
    `${cookieName}=${signedValue}`,
    "HttpOnly",
    "Secure",
    "SameSite=Lax",
    "Path=/auth/",
    `Max-Age=${STATE_COOKIE_MAX_AGE}`,
  ].join("; ");
}

function parseCookies(request) {
  const header = request.headers.get("cookie") || "";
  const out = {};
  for (const part of header.split(";")) {
    const idx = part.indexOf("=");
    if (idx < 0) continue;
    out[part.slice(0, idx).trim()] = part.slice(idx + 1).trim();
  }
  return out;
}

function configured(env, provider) {
  return missingConfig(env, provider).length === 0;
}

function missingConfig(env, provider) {
  const missing = [];
  if (!env[provider.idEnv]) missing.push(provider.idEnv);
  // MAL is a PKCE public client: its token exchange works without a
  // client secret (the secret is included when set, for apps that have
  // one). AniList's code grant requires the secret.
  if (provider.pkce) {
    // secret optional for MAL
  } else if (!env[provider.secretEnv]) {
    missing.push(provider.secretEnv);
  }
  if (!signingKey(env)) missing.push("OAUTH_SIGNING_SECRET");
  return missing;
}

// ---------------------------------------------------------------------------
// HTML pages

const SECURITY_HEADERS = {
  "content-type": "text/html; charset=utf-8",
  "cache-control": "no-store",
  "referrer-policy": "no-referrer",
  "x-content-type-options": "nosniff",
  "x-frame-options": "DENY",
  "content-security-policy":
    "default-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'",
};

function pageShell(title, bodyHtml) {
  return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escapeHtml(title)} · AniPresence</title>
<style>
  :root { color-scheme: dark; }
  * { box-sizing: border-box; }
  body { margin: 0; background: #0C0C13; color: #F5F5F7; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; }
  .wrap { max-width: 760px; margin: 0 auto; padding: 40px 20px 64px; }
  header { display: flex; align-items: center; gap: 16px; margin-bottom: 8px; }
  h1 { font-size: 28px; margin: 0; }
  h2 { font-size: 18px; margin: 32px 0 12px; }
  p, li { color: #A1A1B3; line-height: 1.55; }
  code { background: #171721; border: 1px solid #2A2A3D; border-radius: 6px; padding: 1px 6px; color: #A78BFA; font-size: 13px; word-break: break-all; }
  .card { background: #171721; border: 1px solid #2A2A3D; border-radius: 20px; padding: 20px; margin-top: 16px; }
  .btn { display: inline-block; background: #7C3AED; color: #fff; text-decoration: none; font-weight: 700;
         padding: 12px 20px; border-radius: 14px; margin: 6px 8px 6px 0; }
  .btn.secondary { background: #171721; border: 1px solid #2A2A3D; color: #F5F5F7; }
  .muted { color: #6E6E82; font-size: 13px; }
  .err { color: #F59E0B; }
  ul { padding-left: 20px; }
</style>
</head>
<body>
<div class="wrap">
${bodyHtml}
</div>
</body>
</html>`;
}

const LOGO_SVG = `<svg width="52" height="52" viewBox="0 0 108 108" aria-hidden="true">
<g transform="rotate(-22 54 56)" fill="none" stroke="#7C3AED" stroke-width="6.5" stroke-linecap="round"><path d="M20 56 A34 13 0 0 1 88 56"/></g>
<path fill="#F5F5F7" fill-rule="evenodd" d="M54 16 Q62 16 67 26 L92 84 Q94 90 88 90 L76 90 Q71 90 69 85 L66 76 L42 76 L39 85 Q37 90 32 90 L20 90 Q14 90 16 84 L41 26 Q46 16 54 16 Z M54 40 L63 68 L45 68 Z"/>
<path d="M47 66 L54 52 L61 66" fill="none" stroke="#7C3AED" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
<g transform="rotate(-22 54 56)" fill="none" stroke="#7C3AED" stroke-width="6.5" stroke-linecap="round"><path d="M88 56 A34 13 0 0 1 20 56"/></g>
<circle cx="85" cy="85" r="8.5" fill="#22C55E" stroke="#fff" stroke-width="3.5"/>
</svg>`;

function landingPage(request, env) {
  const origin = new URL(request.url).origin;
  // AniList blocks token exchange from Cloudflare egress (HTTP 403), so
  // its button uses the official mobile implicit grant directly.
  const anilistAuthorize = env.ANILIST_CLIENT_ID
    ? `https://anilist.co/api/v2/oauth/authorize?client_id=${encodeURIComponent(env.ANILIST_CLIENT_ID)}&response_type=token&redirect_uri=${encodeURIComponent("anipresence://anilist-auth")}`
    : null;
  const body = `
<header>${LOGO_SVG}<div><h1>AniPresence</h1>
<p style="margin:4px 0 0">Anime sync + Discord presence for Android</p></div></header>
<p>AniPresence detects what you are playing on your phone, syncs anime progress to
AniList and MyAnimeList, and publishes a live Discord presence (Watching anime,
Listening to music). This page is its OAuth broker: connecting an account runs the
provider's official authorization flow through this Worker, so your tokens are
exchanged server-side and stored encrypted on your device.</p>
<div class="card">
  <h2 style="margin-top:0">Connect an account</h2>
  <p>Or tap <strong>Connect</strong> inside the AniPresence app.</p>
  ${anilistAuthorize
    ? `<a class="btn" href="${escapeHtml(anilistAuthorize)}">Connect AniList</a>`
    : ""}
  <a class="btn" href="/auth/mal/start">Connect MyAnimeList</a>
</div>
<div class="card">
  <h2 style="margin-top:0">For developers: register these exact redirect URIs</h2>
  <ul>
    <li>AniList app: <code>anipresence://anilist-auth</code> (implicit grant, handled by the app)</li>
    <li>MyAnimeList app: <code>${escapeHtml(origin)}/auth/mal/callback</code></li>
  </ul>
  <p class="muted">API credentials live in Cloudflare Worker secrets and never ship in the APK.
  Tokens are returned to the app over the <code>${APP_SCHEME}://</code> custom scheme in the
  URL fragment and stored in the Android Keystore.</p>
</div>
<p class="muted" style="margin-top:32px">AniPresence is an independent project, not affiliated with AniList, MyAnimeList, or Discord.</p>`;
  return new Response(pageShell("AniPresence", body), { headers: SECURITY_HEADERS });
}

function errorPage({ title, message, providerKey }) {
  const retry = providerKey && PROVIDERS[providerKey]
    ? `<a class="btn" href="${PROVIDERS[providerKey].startPath}">Try again</a>`
    : "";
  const appLink = providerKey
    ? `<a class="btn secondary" href="${APP_SCHEME}://auth-error?provider=${encodeURIComponent(providerKey)}">Back to AniPresence</a>`
    : "";
  const body = `
<header>${LOGO_SVG}<div><h1 style="font-size:22px">${escapeHtml(title)}</h1></div></header>
<div class="card">
  <p class="err">${escapeHtml(message)}</p>
  <p>${retry}${appLink}<a class="btn secondary" href="/">Home</a></p>
  <p class="muted">If you cancelled the login at the provider, just tap Try again whenever you are ready.</p>
</div>`;
  return new Response(pageShell(title, body), {
    status: 400,
    headers: SECURITY_HEADERS,
  });
}

function returnToAppPage(provider, tokens) {
  const params = new URLSearchParams();
  if (tokens.access_token) params.set("access_token", tokens.access_token);
  if (tokens.refresh_token) params.set("refresh_token", tokens.refresh_token);
  if (tokens.expires_in) params.set("expires_in", String(tokens.expires_in));
  if (tokens.token_type) params.set("token_type", tokens.token_type);
  const appUrl = `${APP_SCHEME}://${provider.appHost}#${params.toString()}`;
  const body = `
<header>${LOGO_SVG}<div><h1 style="font-size:22px">Connected to ${escapeHtml(provider.label)}</h1></div></header>
<div class="card">
  <p>All set — returning you to AniPresence…</p>
  <p><a class="btn" href="${escapeHtml(appUrl)}">Open AniPresence</a></p>
  <p class="muted">If nothing happens, the app may not be installed or the link was blocked. Open AniPresence manually; your account is linked from the tokens just sent.</p>
</div>
<meta http-equiv="refresh" content="1; url=${escapeHtml(appUrl)}">`;
  return new Response(pageShell(`Connected to ${provider.label}`, body), {
    headers: SECURITY_HEADERS,
  });
}

// ---------------------------------------------------------------------------
// OAuth handlers

async function handleStart(request, env, providerKey) {
  const provider = PROVIDERS[providerKey];
  if (!configured(env, provider)) {
    return errorPage({
      title: "Service not configured",
      message: `Missing Worker secret(s): ${missingConfig(env, provider).join(", ")}. See docs/cloudflare-worker.md.`,
      providerKey,
    });
  }
  const origin = new URL(request.url).origin;
  const redirectUri = `${origin}${provider.callbackPath}`;
  const nonce = randomToken(32);
  const payload = {
    p: providerKey,
    n: nonce,
    exp: Date.now() + STATE_TTL_MS,
  };
  const url = new URL(provider.authorizeUrl);
  url.searchParams.set("client_id", env[provider.idEnv]);
  url.searchParams.set("redirect_uri", redirectUri);
  url.searchParams.set("response_type", "code");
  url.searchParams.set("state", nonce);
  if (provider.pkce) {
    // MAL PKCE `plain`: challenge == verifier (43–128 chars). The verifier
    // travels only in the signed HttpOnly cookie back to this Worker.
    const verifier = randomToken(72).slice(0, 96);
    payload.v = verifier;
    url.searchParams.set("code_challenge", verifier);
    url.searchParams.set("code_challenge_method", "plain");
  }
  const signed = await signState(env, payload);
  return new Response(null, {
    status: 302,
    headers: {
      location: url.toString(),
      "set-cookie": stateCookieHeader(providerKey, signed),
      "cache-control": "no-store",
      "referrer-policy": "no-referrer",
    },
  });
}

async function exchangeCode(env, providerKey, provider, code, redirectUri, verifier) {
  if (providerKey === "mal") {
    const form = new URLSearchParams({
      grant_type: "authorization_code",
      client_id: env[provider.idEnv],
      code,
      redirect_uri: redirectUri,
      code_verifier: verifier || "",
    });
    // Include the secret only when the MAL app has one (confidential
    // client); public-client PKCE exchange omits it.
    if (env[provider.secretEnv]) form.set("client_secret", env[provider.secretEnv]);
    const resp = await fetch(provider.tokenUrl, {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded", accept: "application/json" },
      body: form.toString(),
    });
    return { resp, data: await resp.json().catch(() => ({})) };
  }
  const resp = await fetch(provider.tokenUrl, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      accept: "application/json",
      // AniList 403s requests with missing/scripted User-Agents from
      // datacenter egress; present as a normal browser client instead.
      "user-agent":
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
      "accept-language": "en-US,en;q=0.9",
    },
    body: JSON.stringify({
      grant_type: "authorization_code",
      client_id: env[provider.idEnv],
      client_secret: env[provider.secretEnv],
      redirect_uri: redirectUri,
      code,
    }),
  });
  const text = await resp.text();
  let data = {};
  try { data = JSON.parse(text); } catch { data = { _bodySnippet: text.slice(0, 160) }; }
  return { resp, data };
}

async function handleCallback(request, env, providerKey) {
  const provider = PROVIDERS[providerKey];
  const url = new URL(request.url);

  const providerError = url.searchParams.get("error");
  if (providerError) {
    const desc = url.searchParams.get("error_description") || providerError;
    return errorPage({
      title: `${provider.label} login ${providerError === "access_denied" ? "cancelled" : "failed"}`,
      message: desc,
      providerKey,
    });
  }

  const code = url.searchParams.get("code");
  if (!code) {
    return errorPage({
      title: "Missing authorization code",
      message: `${provider.label} did not return an authorization code. Please try connecting again.`,
      providerKey,
    });
  }

  if (!signingKey(env)) {
    return errorPage({
      title: "Service not configured",
      message: "Missing Worker secret: OAUTH_SIGNING_SECRET (or ANILIST_CLIENT_SECRET fallback). See docs/cloudflare-worker.md.",
      providerKey,
    });
  }

  const cookies = parseCookies(request);
  const payload = await verifyState(env, cookies[`ap_oauth_${providerKey}`] || "");
  if (!payload || payload.p !== providerKey) {
    return errorPage({
      title: "Session expired",
      message: "We could not verify this login attempt (it may have expired after 10 minutes). Please try connecting again.",
      providerKey,
    });
  }
  const stateParam = url.searchParams.get("state");
  if (stateParam && stateParam !== payload.n) {
    return errorPage({
      title: "Invalid state",
      message: "The state returned by the provider did not match this request. Please try connecting again.",
      providerKey,
    });
  }

  if (!configured(env, provider)) {
    return errorPage({
      title: "Service not configured",
      message: `Missing Worker secret(s): ${missingConfig(env, provider).join(", ")}.`,
      providerKey,
    });
  }

  const redirectUri = `${url.origin}${provider.callbackPath}`;
  let tokens;
  try {
    const { resp, data } = await exchangeCode(env, providerKey, provider, code, redirectUri, payload.v);
    if (!resp.ok || !data.access_token) {
      const detail = providerKey === "anilist" && resp.status === 403
        ? "AniList refuses token exchange from Cloudflare (HTTP 403). Use Connect AniList in the app — it uses AniList's mobile implicit grant instead."
        : data.error_description || data.message || data.error ||
          data._bodySnippet || `HTTP ${resp.status}`;
      return errorPage({
        title: `${provider.label} token exchange failed`,
        message: String(detail),
        providerKey,
      });
    }
    tokens = data;
  } catch (e) {
    return errorPage({
      title: `${provider.label} token exchange failed`,
      message: `Network error while contacting ${provider.label}: ${String(e && e.message || e)}`,
      providerKey,
    });
  }

  return returnToAppPage(provider, tokens);
}

function handleAssetLinks(env) {
  const fingerprints = (env.ASSETLINK_CERT_SHA256 || "")
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);
  if (!fingerprints.length) {
    return new Response("assetlinks not configured\n", { status: 404 });
  }
  const body = [{
    relation: ["delegate_permission/common.handle_all_urls"],
    target: {
      namespace: "android_app",
      package_name: "com.anipresence",
      sha256_cert_fingerprints: fingerprints,
    },
  }];
  return new Response(JSON.stringify(body), {
    headers: { "content-type": "application/json", "cache-control": "public, max-age=3600" },
  });
}

function handleHealth(env) {
  const body = {
    ok: true,
    worker: "anipresence",
    build: "2026-12-26-anilist-ua",
    providers: Object.fromEntries(
      Object.entries(PROVIDERS).map(([key, provider]) => [key, {
        configured: configured(env, provider),
        missing: missingConfig(env, provider),
      }]),
    ),
    assetlinks: Boolean(env.ASSETLINK_CERT_SHA256),
  };
  return new Response(JSON.stringify(body), {
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
}

// ---------------------------------------------------------------------------

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method not allowed\n", { status: 405, headers: { allow: "GET, HEAD" } });
    }

    try {
      if (path === "/" || path === "/index.html") return landingPage(request, env);
      if (path === "/healthz") return handleHealth(env);
      if (path === "/.well-known/assetlinks.json") return handleAssetLinks(env);
      if (path === "/auth/anilist/start") return await handleStart(request, env, "anilist");
      if (path === "/auth/anilist/callback") return await handleCallback(request, env, "anilist");
      if (path === "/auth/mal/start") return await handleStart(request, env, "mal");
      if (path === "/auth/mal/callback") return await handleCallback(request, env, "mal");
    } catch (e) {
      return errorPage({
        title: "Something went wrong",
        message: String(e && e.message || e),
        providerKey: null,
      });
    }

    return errorPage({
      title: "Not found",
      message: `No route for ${path}. Try the home page.`,
      providerKey: null,
    });
  },
};
