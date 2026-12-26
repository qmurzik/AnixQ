/**
 * Official VK API metadata resolver. No arbitrary fetches, no media downloads.
 * Allowlist entries represent owner-approved clips; deployment is deny-by-default.
 */
const VK_API = 'https://api.vk.com/method/video.get';
const API_VERSION = '5.199';
const ID = /^(-?[1-9]\d{0,14})_([1-9]\d{0,14})$/;
const WATCH = /^\/video(-?[1-9]\d{0,14})_([1-9]\d{0,14})\/?$/;
const VK_HOSTS = new Set(['vk.com', 'www.vk.com', 'vkvideo.ru', 'www.vkvideo.ru']);
const QUALITIES = [2160, 1440, 1080, 720, 480, 360, 240, 144];

export function parseVideoId(value) {
  if (typeof value !== 'string' || value.length > 256) return null;
  if (ID.test(value)) return value;
  try {
    const url = new URL(value);
    if (url.protocol !== 'https:' || !VK_HOSTS.has(url.hostname) ||
        url.username || url.password || url.port || url.hash) return null;
    const match = url.pathname.match(WATCH);
    return match ? match[1] + '_' + match[2] : null;
  } catch { return null; }
}

function json(status, data) {
  return new Response(JSON.stringify(data), {status, headers: {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff'
  }});
}

async function equalSecret(expected, actual) {
  if (typeof expected !== 'string' || expected.length < 24 ||
      typeof actual !== 'string' || actual.length > 512) return false;
  const encoder = new TextEncoder();
  const [a,b] = await Promise.all([expected,actual].map(s =>
    crypto.subtle.digest('SHA-256', encoder.encode(s))));
  const left = new Uint8Array(a), right = new Uint8Array(b);
  let diff = 0;
  for (let i=0; i<left.length; i++) diff |= left[i] ^ right[i];
  return diff === 0;
}

async function readJson(message, maxBytes) {
  const size = Number(message.headers.get('content-length'));
  if (Number.isFinite(size) && size > maxBytes) throw new RangeError();
  if (!message.body) throw new SyntaxError();
  const reader = message.body.getReader();
  const decoder = new TextDecoder('utf-8', {fatal:true});
  let data = '', count = 0;
  try {
    for (;;) {
      const {done,value} = await reader.read();
      if (done) break;
      count += value.byteLength;
      if (count > maxBytes) {
        await reader.cancel();
        throw new RangeError();
      }
      data += decoder.decode(value, {stream:true});
    }
    data += decoder.decode();
    return JSON.parse(data);
  } finally { reader.releaseLock(); }
}

function configuredClip(raw, id) {
  try {
    const map = JSON.parse(raw || '{}');
    if (!map || Array.isArray(map) || typeof map !== 'object' ||
        !Object.hasOwn(map,id)) return null;
    const mode = map[id];
    return mode === 'embed' || mode === 'direct' ? mode : null;
  } catch { return null; }
}

function approvedHosts(raw) {
  // Exact hostnames only: no wildcard or cross-host fallback.
  return new Set(String(raw || '').split(',').map(s=>s.trim().toLowerCase())
    .filter(s=>/^[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?$/.test(s) && s.includes('.')));
}

function approvedFile(raw, hosts, secret) {
  if (typeof raw !== 'string' || raw.length > 4096 ||
      (secret && raw.includes(secret))) return null;
  try {
    const u = new URL(raw);
    if (u.protocol !== 'https:' || u.port || u.username || u.password ||
        u.hash || !hosts.has(u.hostname)) return null;
    if ([...u.searchParams].some(([k,v])=>
      /^(access_token|authorization|client_secret|api_key)$/i.test(k) || v===secret)) return null;
    return u.href;
  } catch { return null; }
}

function safeText(value, secret) {
  if (typeof value !== 'string' || (secret && value.includes(secret))) return '';
  return value.slice(0,240);
}

/**
 * Dependency injection allows testing with metadata-only mock responses.
 * Production always requests the fixed VK endpoint, not input-derived hosts.
 */
export function createHandler(fetchImpl = globalThis.fetch) {
  return async function handle(request, env) {
    const path = new URL(request.url).pathname;
    if (path === '/health' && request.method === 'GET') return json(200, {ok:true});
    if (path !== '/resolve') return json(404, {error:'not_found'});
    if (request.method !== 'POST') return json(405,{error:'method_not_allowed'});
    if (typeof env?.RESOLVER_API_KEY !== 'string' || env.RESOLVER_API_KEY.length < 24 ||
        typeof env?.VK_ACCESS_TOKEN !== 'string' || !env.VK_ACCESS_TOKEN.length)
      return json(503,{error:'resolver_not_configured'});
    const bearer = request.headers.get('authorization') || '';
    if (!bearer.startsWith('Bearer ') ||
        !await equalSecret(env.RESOLVER_API_KEY,bearer.slice(7)))
      return json(401,{error:'unauthorized'});
    if (request.headers.get('content-type')?.split(';')[0].trim().toLowerCase() !== 'application/json')
      return json(415,{error:'json_required'});
    let body;
    try { body = await readJson(request,1024); }
    catch (e) { return e instanceof RangeError ?
      json(413,{error:'request_too_large'}) : json(400,{error:'invalid_json'}); }
    const id = parseVideoId(body?.video);
    if (!id) return json(400,{error:'invalid_video'});
    const mode = configuredClip(env.VIDEO_ALLOWLIST,id);
    if (!mode) return json(403,{error:'video_not_approved'});
    const params = new URLSearchParams({
      videos:id, v:API_VERSION, access_token:env.VK_ACCESS_TOKEN
    });
    let upstream;
    try {
      const response = await fetchImpl(VK_API,{
        method:'POST', headers:{'content-type':'application/x-www-form-urlencoded',
          'accept':'application/json'}, body:params, redirect:'error',
        signal:AbortSignal.timeout(6000)
      });
      if (!response.ok) return json(502,{error:'vk_unavailable'});
      upstream = await readJson(response,262144);
    } catch { return json(502,{error:'vk_unavailable'}); }
    if (upstream?.error) return json(502,{error:'vk_api_rejected'});
    const items = upstream?.response?.items;
    if (!Array.isArray(items)) return json(502,{error:'vk_invalid_response'});
    const item = items.find(v=>String(v?.owner_id)+'_'+String(v?.id)===id);
    if (!item) return json(404,{error:'video_not_available'});
    const metadata = {id, title:safeText(item.title,env.VK_ACCESS_TOKEN),
      duration:Number.isSafeInteger(item.duration) && item.duration>=0 ? item.duration:null,
      watchUrl:'https://vkvideo.ru/video'+id};
    if (mode === 'direct') {
      const hosts=approvedHosts(env.DIRECT_HOST_ALLOWLIST);
      const files=QUALITIES.flatMap(height=>{
        const url=approvedFile(item.files?.['mp4_'+height],hosts,env.VK_ACCESS_TOKEN);
        return url ? [{height,url}] : [];
      });
      if (files.length) return json(200,{...metadata,mode:'direct',files});
    }
    // Official player is an external user-visible fallback; no media extraction.
    return json(200,{...metadata,mode:'embed_only',reason:mode==='embed'?
      'direct_playback_not_approved':'authorized_files_unavailable'});
  };
}

export default { fetch(request,env) { return createHandler()(request,env); } };
