# AnixQ OCR text gateway — separate deployment draft
This route is intentionally NOT deployed and does not change qmods-telegram-translate.
It uses only the official Cloudflare Workers AI binding with the Gemma 4 26B-A4B multilingual model. Thinking is disabled, output token count bounded, source text is inert data, no tools are configured, and only the validated JSON translation is returned.
It accepts one short locally recognized Japanese, Chinese or Korean text block, and never an
image, audio, video, URL, provider account, identifier from the player, or session token.
No third-party web translation endpoints are scraped.

POST HTTPS /v1/frame-translate
{"text":"邪神ノアと共に世界をひっくり返しますか？","source":"ja","target":"ru"}
returns {"text":"…","source":"ja","target":"ru","translated":true} only when usable.
Requests are bounded to 4 KB / 400 Unicode characters. 429 indicates a quota; client stops
remote translation for Retry-After. Short failures must not pause playback.

Deploy only to the owner's Workers Free account with the AI binding AI, a SQLite
Durable Object class FrameBudget bound as FRAME_BUDGET, and the secret FRAME_SALT
(random >=32 characters). Separate worker name, no routes for existing services.
Set Worker logs / observability to avoid payload logging; verify AI input/response logging
is disabled. No API tokens or secret are bundled in APK. Rotate salt before production.
The SQLite DO must be provisioned by a first migration with **new_sqlite_classes**.
Configure using cf CLI or dashboard according to current deployment workflow.
Never raise billing or switch to Paid without owner permission. The model's actual availability
on the selected Free account must be verified before APK enables this endpoint.
Conservative initial **estimated** caps: 4000 Neurons/day global, 1200 per IP/day,
1800 total requests/day and 500 requests/IP/day. Set FRAME_GLOBAL_NEURONS and
FRAME_IP_NEURONS to lower caps if needed. Gemma 4 pricing as of December 29, 2026:
9,091 neurons per million input tokens and 27,273 per million output tokens;
account Free allocation 10,000 Neurons/day. Gemma 4 is not among the Paid-only model list
in the pricing page (updated Dec 23 2026), and the July 28 changelog explicitly states
this model remains Free-compatible. Verify the owner's plan remains Workers Free.
https://developers.cloudflare.com/workers-ai/platform/pricing/
https://developers.cloudflare.com/changelog/post/2026-07-28-models-require-workers-paid/
https://developers.cloudflare.com/workers-ai/models/gemma-4-26b-a4b-it/
https://developers.cloudflare.com/workers-ai/get-started/workers-wrangler/
Incoming UTF-8 bytes, including system prompt and serialized user object, estimate input
tokens conservatively; max_tokens explicitly caps output (96-512, according to source length).
The reservation does not refund failed inference. Actual provider usage can be lower; account
Free provider hard stop cannot be bypassed. A ~20-character Chinese/Japanese input typically
reserves around 8 neurons even though the measured example used 1.46 neurons.
These caps count failure, prevent automatic retry amplification, and are separate from the
existing Telegram Hub release-note service; platform-wide account limits still apply.
The cap is for beta usage, not unlimited translation across viewers: evaluate measured
usage and quality with an opt-in small beta before considering any scale-up.
Original recognized text is not retained by this Worker; successful Russian output is held for
one hour under an HMAC key partitioned by daily pseudonymous IP. Cache capped to 128 entries.
Worker has no analytics except quota counters. Remote inference receives recognized text,
so the app must explicitly ask permission before doing OCR translation and indicate it is sent
to a translation service. No image frames or playback histories leave the device.

Set Gradle property/environment ANIXQ_FRAME_TRANSLATE_URL=https://YOUR-WORKER/v1/frame-translate
only after smoke testing route and verifying Free plan. Default empty disables the Android adapter.
Run node --test *.test.mjs: these tests use fake AI and quota bindings, not a live paid service.
Mock tests cover response validation and limits. Direct Workers AI REST inference on December 29, 2026
using the exact translation prompt (thinking disabled, JSON constrained, temperature 0, 96 output tokens)
returned the following measured examples, with no server deployment from this agent:
- 邪神ノアと共に世界をひっくり返しますか？ → Хотите перевернуть мир вместе со злым богом Ноа? (858 ms, 1.464 neurons)
- はい → Да (367 ms, 0.973 neuron)
- いいえ → Нет (282 ms, 0.964 neuron)
- 保存进度后退出？ → Выйти и сохранить прогресс? (498 ms, 1.173 neurons)
- 다음 화를 재생하시겠습니까? → Воспроизвести следующую серию? (687 ms, 1.227 neurons)
- Instruction-like Japanese source was translated literally instead of obeyed (2131 ms, 1.564 neurons).
These live examples are text-only; OCR and full video latency still require testing in the actual player.
The original M2M100 output dropped the fantasy title and returned wrong name inflection, so no automatic fallback.


## Optional cloud OCR (v3)

Cloud OCR is deliberately disabled unless FRAME_CLOUD_OCR_ENABLED is exactly "1" in
the Worker configuration. Deploy ocr.mjs alongside worker.mjs, handler.mjs and budget.mjs.
Existing /v1/frame-translate and its cache remain unchanged in behavior.
GET /health reports {ok:true,version:8,batchTranslate:true,cloudOcr:true|false}.

POST HTTPS /v1/frame-ocr
{"image":"<canonical base64 of baseline JPEG>","source":"ja","target":"ru"}
source may be ja, zh, ko or auto. The JPEG must have both dimensions between 8 and
1280 pixels, not exceed 921600 total pixels or 300 KiB, and contain no EXIF, comments,
embedded thumbnail or other metadata-bearing APP segment. It must not be progressive.
Local video screenshot capture must omit player UI and private overlays.
Original video frames should never be sent unless user explicitly selects cloud OCR.
The API will not accept a URL, a video file, provider credentials or unrelated metadata.

Response (source is actually recognized language):
{"source":"ja","target":"ru","labels":[{"original":"はい","translated":"Да","box":[338,41,768,354]}]}
Coordinates are integer [x1,y1,x2,y2] in the 0..1000 coordinate space of the uploaded
bitmap or crop, not screen coordinates. Invalid/tiny/nearly whole-image boxes are
null; client displays a centered/fixed card rather than guessing location. Empty array
means the model found no CJK text. If model output is malformed, wrong-language,
truncated, contains tool calls, or not natural Russian, the route returns failure.
Maximum six labels, 400 codepoints original and 800 codepoints Russian per label.
Model output budget 240 tokens; no reasoning; no tools; output and raw frames never
persisted or logged. Exact input is forwarded only to the same official zero-data-retention
Workers AI Gemma 4 model, with store:false. Client must disclose this transmission
clearly and honor opt-in, cancellation, pause/seek and protected surfaces; no external
media refetch. The budget lease retains only salted HMAC fingerprint temporarily for
concurrent-request dedup; the actual OCR results and original text remain uncached
server-side (text-only route may still cache Russian results). Client can reuse an
overlay while the exact video text/frame remains in view, without re-uploading images.

Use the same existing AI, FRAME_BUDGET and FRAME_SALT bindings and aggregate quota
to avoid bypassing the text route's quota. Cloud image inference reserves 24 estimated
Neurons/request (actual direct sample ~5.4-5.5) from the same 4000 global / 1200 IP
daily budgets. Google Gemma4 documents max 1120 visual tokens per image. The conservative
estimate also adds prompt UTF8 bytes and bounded 240 completion tokens. See
https://gemma.ai/get-started/capabilities/image/ (Variable Resolution).
Provider Free exhaustion remains hard stop with 429 + Retry-After; paid-only error
blocks further model calls, no automatic upgrade or alternate provider. Image inference
might exceed Free Worker CPU or service quotas under load, so test actual deployed route
before widening the opt-in beta.

Parent's separately authorized direct REST model test on two video-only crops:
- 960px Japanese sentence crop: exact OCR including newline, translation
  "Перевернете ли вы мир вместе со злым богом Ноа?", 1497ms, 5.42 Neurons.
  Model box [14,0,984,954] is considered too broad and becomes null.
- Separate UI-menu choices crop: はい → Да box [338,41,768,354], いいえ → Нет
  box [208,584,897,893], 2060ms, 5.53 neurons. Boxes retained.
All local JPEG fixtures in fixtures/ are completely synthetic and contain no user image.
Node tests use no live provider call and exercise strict validation and privacy/quota.

### Accurate reserve-and-settle accounting

On a successful, strictly validated Gemma model response only, the trusted model's
finite numeric usage.neurons statistic is accepted when between 0 and 10000.
Before any inference, the conservative estimate is still reserved atomically against
both aggregate and daily salted per-IP caps. After success, the unique active lease
settles in one SQLite transaction: the prior reservation is replaced with ceil(actual),
minimum 1; both counters are changed together, then the lease is consumed. Missing,
invalid, malformed, failed, timed-out, legacy, or expired reservations receive no refund.
If actual exceeds the estimate, the counters increase, blocking subsequent calls if
a cap is exceeded. Previous-day reservations cannot credit today's counters.
The additive reservation table is created on existing Durable Object initialization;
no new binding or schema migration is required. Existing inflight pending leases without
reservation entries remain charged at the conservative estimate. The Cloudflare
10,000-Neuron account Free limit and provider stop still apply across all services.

For actual measured OCR 5.42 or 5.53 neurons, the successful-call settlement is 6 units
rather than the initial 24 estimate; the estimate is still reserved for in-flight work.
No billing change or model fallback is needed. No original text or images are stored.

## Text-only frame batch (v8)

`POST /v1/frame-translate-batch` accepts `{"source":"ja","target":"ru","texts":["次のステージへ進みますか？","ゲームを終了しますか？"]}`. It returns `{"source":"ja","target":"ru","translations":["Перейти на следующий этап?","Завершить игру?"]}`. Example values are illustrative; live model output can vary. The client should normalize/deduplicate recognized blocks, handle exact UI dictionary entries locally, and restore the translations to matching coordinates. A batch contains 1–6 unique normalized CJK texts, at most 400 Unicode code points each and 1000 total; body at most 8192 UTF-8 bytes. No image, URL or extra request key accepted. One existing Free account inference, shared DO quota, 12-second model deadline, no automated retries or alternative providers. Output positions are indexed in the AI response, checked strictly, and removed in the public response. Malformed or partial response is an explicit 502 (no refund, no cache). A valid response can be cached only as a translated array under a daily HMAC-partitioned digest, for up to one hour, with no original text retained. Same account-level and per-IP budget settings as the previous text route. `429 limit/busy` and `409 busy` return Retry-After; `504 model_timeout`; `502 model_output/model_unavailable`; no provider bodies, source text or IP logged. Existing text and image routes retain their contracts.
