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

