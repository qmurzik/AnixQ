# AnixQ ID provider links (staging)

## Contract

AnixQ ID and third-party services are different accounts. Provider metadata
helps a user remember which services they use and see whether this device
needs a separate sign-in. It is **not** a server-verified relationship to an
external account. It gives neither the server nor other devices access to the
provider account. It does not unlock any catalogue or video.

All methods require the current AnixQ ID session in `Authorization: Bearer ...`,
over the trusted AnixQ HTTPS endpoint.

| Method | Endpoint | Result |
|---|---|---|
| GET | `/v1/providers` | `{"providers":[status,...]}`; one entry for every supported provider |
| PUT | `/v1/providers/{provider}` | Single updated status object. Body is exactly `{"connected":true}` or `{"connected":false}` |
| DELETE | `/v1/providers/{provider}` | Single cleared status object; forget metadata for this AnixQ account, including this device and other devices |

Allowed provider keys: `animelib`, `shikimori`, `yummy`.

Example status (connected elsewhere, not this AnixQ session):

```json
{
  "provider": "yummy",
  "configured": true,
  "local_connected": false,
  "reauth_required": true,
  "verification": "client_reported",
  "updated_at": 1798449600
}
```

`configured` remembers that the user reported a successful local sign-in at
least once, until they choose to forget the metadata. `local_connected`
means this particular AnixQ session reported a successful local sign-in and
has not reported disconnect. It is only a hint; the device must verify its
actual local provider authorization before using provider features. Report
`true` only when the local authorized integration has confirmed a successful
sign-in/profile request. Report `false` when that local grant expires or is
removed. On a fresh AnixQ session no report is carried over automatically; the
client can re-check its separately stored provider credentials and report
success, otherwise prompt for provider reauthorization.

A local disconnect does not erase other sessions' status or the account's
remembered preference. The account-wide delete only removes metadata. It does
not revoke a third-party token, wipe credentials on other devices, or sign
out a provider account. UI should call this action "Forget provider link",
not "Revoke provider access". A later successful explicitly linked local
sign-in can establish metadata again.

Metadata is isolated by the authenticated AnixQ account and current session;
no client-submitted account or session IDs are accepted. Logout/revocation,
session cleanup and account deletion cascade through their relevant rows.
There is no provider credential field, provider user ID, name, arbitrary
string, or passthrough data. Extra fields and non-boolean values are rejected
without echoing them. Do not put provider credentials or private stream URLs
into account library documents, remote commands, pairing, rooms, logs or
backup exports.

## Audit and limitations (2026-12-28)

* **Shikimori**: [official OAuth2 guide](https://shikimori.io/oauth) documents
  registering the app and exact redirect URI, unique state, public-client
  PKCE with SHA-256, confidential-client credentials, and refresh rotation.
  A future server OAuth flow could be authorized using a new registered
  confidential client and explicit user consent; it would require correct
  callback security, secret storage, consent scopes, serialized refresh and
  revocation. Existing user tokens are not transferred by this implementation.
  Existing Android/iOS auth uses local sessions and legacy OAuth/web-session
  paths; those paths are not evidence of a reusable server grant. In particular,
  cookies/CSRF from existing local web sessions must **not** be uploaded.
  A public client losing the rotated grant must request reauthorization.
* **YummyAnime**: [official API Swagger](https://api.yani.tv/swagger)
  documents personal-use API access, app registration and public
  `X-Application` key, user authentication via `/profile/login`, separate
  bearer token, two-week token lifetime and refresh every 2–3 days with
  `/profile/token`. Commercial use requires contacting the provider.
  There is no documented delegated server grant/token-transfer mechanism in
  that contract. Keep direct local sign-in and provider restrictions. Existing
  Android `YummyAccount` keeps the personal token encrypted with Keystore and
  `YummyAnime` refreshes it; the repo’s `docs/yummyanime-android.md` notes
  no real account-authorized live test. User must solve provider challenges,
  not relay or bypass them. No passwords or personal/application tokens move
  to AnixQ ID.
* **AnimeLib**: existing Android `LibAuth` uses the site's OAuth PKCE flow
  with its site callback and `Api.exchangeCode`/refresh. iOS has a separate
  local client. An authorized third-party server integration/automatic device
  transfer was not verifiable from official public provider documentation
  during this audit. The existing site flow does not establish permission for
  central credential transfer. No new server auth, credential collection,
  undocumented endpoint or bypass is added.

Windows/other platforms without a direct authorized local provider login
must show the remembered metadata / need-to-authorize state rather than
pretending an AnixQ ID login authenticates the provider. Actual cross-device
provider grant sharing is explicitly **not implemented**. This staging API is
independent of playback and must never be used to determine entitlement.

## Synthetic tests

Run from `server/anixq_id`:

```sh
python -m unittest -v test_api test_provider_links
```

Tests use only synthetic AnixQ accounts and SQLite, checking per-account
isolation, per-session status, local reset, account-wide forgetting, rejection
of credentials and arbitrary identity metadata, revocation/deletion cascades,
and idempotent migration on an existing DB. They do not authenticate real
provider accounts or prove access to protected playback.
