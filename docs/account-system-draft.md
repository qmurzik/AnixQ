# AnixQ ID — implementation draft

Status: staging design only. No production deployment, migration, or changes to existing sign-in.

## User flow
- Guests keep the current offline library and all existing supported provider features.
- Create an AnixQ account. A first login asks whether to import that local profile's library once.
- A TV can show a short-lived QR/device code. An already authenticated user confirms the new device explicitly.
- Devices inherit the cloud library and settings; existing device-specific settings remain local unless opted in.
- Provider cards show connected, reauthorization required, unavailable and disconnected states. Each provider is authorized independently; there is no shared provider account.
- Sign-out revokes that device's session. An account page supports other session revocation, export, deletion and recovery.

## Staging architecture
- Prefer an isolated service on the existing VPS, subject to checking actual availability, CPU/RAM/disk, VPN isolation and HTTPS domain ownership. No extra paid server needed initially.
- Existing public edge worker remains independent; no mixing cache and private account API, no proxying video to the VPS.
- Standard HTTPS API, isolated database/schema, dedicated least-privilege service identity, explicit connection and request limits, encrypted backups and tested restore.
- Use a maintained authentication implementation with memory-hard password hashing (Argon2id preferred), rotating device-specific opaque refresh sessions, hashed token material in storage, rate limiting, session revocation and no credential/body logging.
- Recovery through verified email or offline high-entropy recovery codes; settle method before registration is enabled. No default admin account or hardcoded secrets.

## Sync migration
Current implementation: Android/TV core Store.exportSync()/importSync(), iOS GistSync, docs/sync-format.md, plus live encrypted remote channel. Keep v1 import compatibility.
- Separate AnixQ identity from local multi-person Profiles. Explicit account binding per profile on shared TVs.
- Stage a new sync transport alongside GitHub. Import existing v1 library before enabling new sync; retain original local data and Gist, not the GitHub credential. Start only one writable transport after migration succeeds.
- Sync changes per title/episode/bookmark with revision checks (409 on concurrent stale writes); preserve bookmark removal tombstones and hidden-history timestamps. Watched sets merge, not wholesale overwrite. Server timestamp/clock rules prevent future timestamp poisoning; use per-account authorization and bounded payload sizes.
- Strip remote-control keys and unrelated device credentials from ordinary cloud snapshots. Pair devices via one-time approved exchange; if remote features retained, provision independent per-device keys and rotate when revoked.
- Offline queue, backoff, idempotent writes and test user A/B isolation required.

## Integrations
- Shikimori: registered, permitted OAuth client, state/PKCE and approved redirect. Personal grant only.
- YummyAnime: use documented personal authorization and app registration, respect expiry and API terms. Device currently encrypts personal session with Android Keystore.
- AnimeLib: obtain service-approved integration before moving auth to new server; preserve existing permitted client behavior. Never upload a user's raw password, session cookies, CAPTCHA data or another user's token.
- Keep provider grants separate from sync snapshots. Use provider-supported server-side refresh only when permitted; otherwise authorized device pairing or re-login, and a clear status. If cross-device token sharing is permitted, require explicit enrollment, encryption with user/device-controlled keys, secure storage and revocation; never expose secrets to account admin or logs. Do not bypass playback access controls or subscription requirements.
- Catalog and playback use the existing supported APIs and entitlements. AnixQ account alone does not create entitlement or fix provider outages.

## Release gates
1. Test backend with isolated synthetic accounts.
2. Android shared core transport + phone account UI, separate TV-compatible device login and all focus flows.
3. iOS and Windows client parity (independent platform branches where appropriate).
4. Migration regression, simultaneous edits, deletion/tombstones, user data isolation, revoked-device access, expired service tokens, degraded provider availability and no secrets in GitHub/cache/logs.
5. Staging HTTPS endpoint, backups and recovery verification; real account testing only with authorized test user. No production rollout until these pass.
