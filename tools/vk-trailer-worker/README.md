# VK trailer metadata resolver (optional, independent Worker)

This is an isolated **metadata-only** adapter, not an extractor or media relay. It uses the official VK API `video.get`, schema version 5.199 and a user access token. The API declares optional MP4 fields; those fields are not guaranteed for clips uploaded by third parties. No unauthorized video is extracted. No video or music bytes are fetched in the service or tests.

## Configuration

- Node 20+ (tested with the available Node runtime) for `node --test worker.test.mjs`.
- Production uses the native Workers fetch API without subprocesses or external libraries.
- Install Wrangler separately if approved to deploy.
- Store `VK_ACCESS_TOKEN` and `RESOLVER_API_KEY` with Wrangler secrets, not in Git. Choose a high-entropy resolver key (minimum 24 characters). Never embed it in an APK; use a trusted backend caller.
- Set `VIDEO_ALLOWLIST` to a JSON mapping of exact VK IDs to `"embed"` or `"direct"` modes. Add IDs only after rights holders explicitly approve their use and, if direct, native-player playback. Default is empty.
- Set `DIRECT_HOST_ALLOWLIST` to a comma-separated list of exact authorized HTTPS media hostnames. No wildcard. Default is empty.
- Public deployment routes and preview URLs are disabled; add an approved route and access-control policy only after review. Do not deploy until the account, clip rights, route and token are confirmed. If an embed-only response is returned, present the official watch/player page to the user, never scrape it.

## API

`GET /health` returns readiness of the handler (does not contact VK).

`POST /resolve` with a bearer resolver key, JSON content type and body `{"video":"<approved owner_id>_<approved media_id>"}`. Exact HTTPS VK watch links also accepted. All other domains and IDs are rejected. The Worker sends a POST to the fixed official API host with the private token and one ID, without following redirects.

An approved clip returns metadata and either `mode: "direct"` with available MP4 file URLs (limited to explicitly approved media hosts), or `mode: "embed_only"` with official watch URL. Direct permission and available URLs are separate prerequisites: do not infer playback rights from the presence of a URL. Never cache or publish the response URL list; expiring signed URLs are only valid as allowed by VK.

Errors are deliberately generic; access tokens and upstream error content are not returned. No CORS/open proxy. This Worker does not fetch manifests, segments, trailers or thumbnails and does not create user traffic to videos. Rate-limit the approved route if production use is planned.

## Sources

- [VK official API schema (methods)](https://github.com/VKCOM/vk-api-schema/blob/master/video/methods.json)
- [VK official video objects schema](https://github.com/VKCOM/vk-api-schema/blob/master/video/objects.json)
- [Worker Fetch API](https://developers.cloudflare.com/workers/runtime-apis/fetch/)
- [Workers secrets](https://developers.cloudflare.com/workers/configuration/secrets/)

Unit tests use synthetic URL and metadata fixtures exclusively. No deployed service and no live VK tests without an approved clip/token.
