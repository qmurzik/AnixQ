# AnixQ ID staging

This is an isolated **private loopback-only** account API prototype. Do not expose it directly to public clients. Registration is disabled in the service. No provider credentials or existing user history are used by the staging environment.

Local tests: `python -m unittest -v test_api` (requires httpx for TestClient). Staging service: after checking resources, verify Python 3.11+, venv, and the installer, then run `sh install-staging.sh` as server administrator. It refuses to overwrite an existing deployment. Check `curl http://127.0.0.1:18765/v1/health`. Rollback: `systemctl disable --now anixq-id.service` (retains data).

Required before public use: reviewed TLS endpoint, secure rate limits against the real client IP, independent backups and recovery, abuse protection, privacy/retention information, migration/client tests. This prototype does not yet perform provider authorization or TV device enrollment. Never pass external service passwords, cookies or authorization tokens through the library API.

## Realtime transport (v1)

The API must be available exclusively on HTTPS; `wss://<api>/v1/live` uses
the same deployment. Uvicorn runs one worker because the connection room and
retained player status live in memory. Durable library state remains in SQLite.
The app does not use public MQTT for account sync. No credentials are sent in
a URL, stored as remote state, or relayed to another account.

### WebSocket

- First frame within 8s: `{"type":"auth","session":"<opaque login token>","device":"label","role":"phone|tv|desktop|web"}`.
- Ready: `{"type":"ready","session_id":"<current session id>","account_id":"<account id>","revision":0}`.
  The `revision` allows an immediate REST reconciliation upon connect.
- Active peers list: `{"type":"devices","devices":[{"session_id":"…","device":"registered label","role":"tv","state":{…}}]}`.
  This is also sent when peers join or leave. A client can send `{"type":"devices"}` at any time.
  The optional state is last state for that connection and cleared on disconnect.
- A successful `PUT /v1/library` broadcasts `{"type":"library","revision":n}`
  to **other** connected sessions of the authenticated account. On receipt or reconnect, use GET,
  merge the versioned documents on the client, PUT with the current revision and retry HTTP 409
  after a fresh GET/merge. No durable write is implied by merely connecting a WebSocket.
- To control a selected TV/desktop: send `{"type":"remote-command","target":"<session_id>","command":{"cmd":"pause","id":"<unique id>","at":<Unix seconds>}}`.
  The selected active same-account session gets `{"type":"remote-command","from":"<sender session_id>","command":{…}}`.
  Duplicate command IDs within the connection are ignored, stale timestamps are denied (±300s).
  Offline/unknown/other-account device yields `{"type":"error","error":"device_unavailable"}`.
  Android TV and Windows commands retain their existing payload fields; Windows uses
  `{"kind":"command","id":"…","cmd":"seek:12"}`. No commands are queued when target is offline.
- A remote-controlled TV/desktop sends `{"type":"remote-state","state":{…}}`, which other
  authorized same-account sessions receive as `{"type":"remote-state","from":"<session_id>","state":{…}}`.
  Only allowlisted playback metadata is accepted. Windows can use `{"kind":"state","playback":{…}}`
  and `{"kind":"ack","id":"…"}`; acknowledgments are not retained.
- Phone/device presence and download request: `{"type":"phone","message":{"kind":"presence",…}}`
  or `"kind":"download"`; existing Android phone fields supported. Only other same-account phone/desktop sessions
  see `{"type":"phone","from":"<session_id>","message":{…}}`.
- Optional `{"type":"ping"}` → `{"type":"pong"}`. Invalid payload → `{"type":"error","error":"invalid_message"}`.

Authentication is rechecked against DB expiry and revocation on every input/output and idle checks;
logout/recovery/revoke removes the connection promptly. Replaced session closes code 4009,
expired/revoked 4001, invalid auth/message framing 1008, overload 1013. Clients must discard
local session credentials on 4001 and reauthenticate instead of reconnecting forever.
For initial rollout, 48 concurrent sockets total and 8 per account are supported.
Frames limited to 16 KiB, bounded queues, 300 messages/min per session. The service unit includes
WebSocket protocol implementation and ping/queue limits. The published web remote origin is the
only allowed browser origin (https://qmurzik.github.io); originless native clients remain supported.

### TV / desktop / web pairing

1. Device POSTs `/v1/pair/init` JSON `{"device":"Living-room TV","role":"tv"}`.
   Response 201: `{"device_code":"<secret>","user_code":"ABCD-EFGH","expires_in":300,"interval":3}`.
   The device displays only `user_code` (or QR code carrying **only** this user code); keep `device_code` private.
2. Already signed-in phone POSTs `/v1/pair/inspect` JSON `{"user_code":"ABCD-EFGH"}` with Bearer token.
   Returns `{"device":"Living-room TV","role":"tv","expires_in":…}`. Show device label and explicit
   approve/cancel UI before calling `/v1/pair/confirm` with same JSON and Authorization.
3. Device polls POST `/v1/pair/poll` JSON `{"device_code":"<secret>"}` no more often than the specified interval.
   It receives HTTP 200 `{"status":"pending"}` until approval, then exactly once:
   `{"status":"approved","session":"<new device session token>","session_id":"…","account_id":"…","username":"…","expires":…}`.
   Store safely; reconnect with own session. Session belongs to the approving account, not an arbitrary account.
4. Consumed/expired/revoked proof returns 410; restart pairing. Re-confirming an already confirmed live code → 409.
   If the approval session is revoked before redemption, the pending pairing is invalid.
   A device cannot get tokens from only the user code; the high-entropy device code is mandatory.

Supported roles: tv, desktop, phone, web. Pairing enrolls an **AnixQ** account only; it never copies
third-party passwords, session cookies, access tokens, or GitHub tokens. Browser REST is CORS restricted
to the same published origin. Existing account sync JSON schema stays v1.

### Verification and upgrade

Run `python -m unittest -v test_api test_live` with libraries (httpx required by TestClient).
Backend deployment must install **api.py, live.py, pairing.py** and requirements in the existing
service directory; use an upgrade process preserving `/var/lib/anixq-id/accounts.sqlite3`.
Initialization adds a pairing table without altering existing accounts/sessions/libraries.
Use a single uvicorn worker; do not run independent public instances for realtime with this RAM hub.

## Watch together / private invitation rooms

`wss://<api>/v1/rooms/live` is a separate capability-scoped transport and must
also receive an Nginx WebSocket upgrade. No global topic names, room listing,
provider credentials, source playback URLs or account tokens are relayed.
The creator must be signed in to AnixQ. Anyone **explicitly invited** with the
new high-entropy room link can choose to join as a guest, retaining the browser
invitation workflow and cross-account watch-together feature.

- Generate a cryptographically random 128-bit room invitation (32 lowercase hex
  chars). The native UI can still create/share the link synchronously; the
  creator sends the first frame to instantiate it. No old 10-character room IDs
  accepted. Keep the invite in the link fragment or URL path, **not the API
  query string**.
- First frame for creator:
  `{"type":"hello","mode":"create","room":"<32 hex>","member":"<random client ID>","name":"My name","session":"<AnixQ session>"}`.
  Member ID is 6–96 chars matching `[A-Za-z0-9_-]`. Creator can resume the same
  room after transient socket failure only from the original account/session and
  member ID. New host account/session cannot take over an existing room.
- Guest first frame:
  `{"type":"hello","mode":"join","room":"<invite>","member":"<random member ID>","name":"Guest"}`.
  A valid optional `session` authenticates an existing AnixQ user; guests without
  one have only invite-based room rights, never the account relay rights. If a
  session is supplied and expired/revoked, it is rejected rather than silently
  falling back to guest.
- Ready: `{"type":"ready","host":true|false,"room":"<invite>"}`.
  Standard direct room `join/state/chat/react/poll/vote/leave` JSON frames follow,
  with authoritative registered `from`, `name`, server `sentAt` and browser
  `web` metadata. Only active members of that exact room see frames. No global
  broadcast/discovery. `{"type":"ping"}` → `{"type":"pong"}`.
- Media state is only accepted from the creator; guest state is rejected with
  `host_only` plus the last host state, so guests can resynchronize. Rejoining
  guests or sending `{"type":"join"}` receives latest host state if available.
  It contains title/episode/source identifiers, position, rate and playing only:
  each viewer uses their own supported source credentials/entitlements. Old
  `stream` and `kodik` URLs are omitted deliberately; browser viewers must
  resolve a permitted independent public player or open the native app.
- Members can chat (300 characters), react, start polls and vote; only the
  connection that created a poll can finalize it. Polls expire after 3 minutes.
  Chat/reactions/polls aren't retained on disk; only latest host media state in
  RAM until close. Members may explicitly leave. Creator leave closes the
  room; accidental creator disconnect allows reconnect within 120s.
- Bounds: 6-hour hard TTL; 32 rooms, 12 users/room, 24 room sockets/worker;
  8 KiB per message, rate/queue limited. Closed invite tombstones prevent
  reusing an expired capability during that room lifetime. Logout/revocation
  of the creator's account/session closes their room; logout/revocation of
  an authenticated invited viewer removes that viewer.
- Socket close code 4004 = expired/ended/creator absent too long; 4001 =
  revoked viewer; 4009 = original creator connection replaced; 1013 = load.
  Initial failures emit `{"type":"error","error":"room_expired"| "room_full"|
  "login_required"| "member_in_use"| "invite_in_use"| "rooms_busy"}` before
  close. Guests cannot identify other accounts' active rooms from an ID without
  possessing that invitation capability.

The upgrade installer must now also copy `rooms.py`; test with
`python -m unittest -v test_api test_live test_rooms`.
