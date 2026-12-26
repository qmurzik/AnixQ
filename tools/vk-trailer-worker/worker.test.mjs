import test from 'node:test';
import assert from 'node:assert/strict';
import { createHandler, parseVideoId } from './worker.mjs';

const env={RESOLVER_API_KEY:'a'.repeat(32),VK_ACCESS_TOKEN:'server-token-secret',
  VIDEO_ALLOWLIST:'{"-123_456":"direct","123_456":"embed"}',
  DIRECT_HOST_ALLOWLIST:'approved-media.example'};
const payload={response:{items:[{owner_id:-123,id:456,title:'Approved demo',duration:30,
  files:{mp4_720:'https://approved-media.example/test.mp4',
    mp4_1080:'https://evil.example/forbidden.mp4',
    mp4_480:'https://approved-media.example/private.mp4?access_token=secret'}}]}};
const request=(video,token=env.RESOLVER_API_KEY)=>new Request('https://worker.example/resolve',{
 method:'POST',headers:{authorization:'Bearer '+token,'content-type':'application/json'},
 body:JSON.stringify({video})});
const mock=(data=payload, inspect=()=>{})=>async (url,options)=>{
 inspect(url,options);
 return new Response(JSON.stringify(data),{headers:{'content-type':'application/json'}});
};

test('accepts exact VK IDs and known watch links, not arbitrary URLs',()=>{
 assert.equal(parseVideoId('-123_456'),'-123_456');
 assert.equal(parseVideoId('https://vkvideo.ru/video-123_456'),'-123_456');
 for(const bad of ['https://vkvideo.ru.evil.example/video-123_456','http://vk.com/video-123_456','https://user@vk.com/video-123_456','https://vk.com/video_ext.php','https://vk.com/video-01_456','1_0','https://vk.com:444/video-123_456']) assert.equal(parseVideoId(bad),null,bad);
});
test('returns only exact owner-approved direct file from official metadata',async()=>{
 const handle=createHandler(mock(payload,(url,opts)=>{
  assert.equal(url,'https://api.vk.com/method/video.get');
  assert.equal(opts.method,'POST'); assert.equal(opts.redirect,'error');
  assert.equal(opts.body.get('access_token'),env.VK_ACCESS_TOKEN);
  assert.equal(opts.body.get('videos'),'-123_456');
 }));
 const response=await handle(request('-123_456'),env);
 assert.equal(response.status,200);assert.equal(response.headers.get('cache-control'),'no-store');
 const text=await response.text();assert.ok(!text.includes(env.VK_ACCESS_TOKEN));
 const result=JSON.parse(text);assert.equal(result.mode,'direct');assert.deepEqual(result.files,[{height:720,url:'https://approved-media.example/test.mp4'}]);
});
test('fails closed without both authorization and clip allowlist',async()=>{
 let calls=0;const handle=createHandler(async()=>{calls++;throw Error()});
 assert.equal((await handle(request('-123_456','bad'),env)).status,401);
 assert.equal((await handle(request('123_789'),env)).status,403);
 assert.equal((await handle(request('-123_456'),{...env,VIDEO_ALLOWLIST:'{}'})).status,403);
 assert.equal((await handle(request('-123_456'),{...env,VK_ACCESS_TOKEN:''})).status,503);
 assert.equal(calls,0);
});
test('embed-only approval cannot disclose files',async()=>{
 const handle=createHandler(mock({response:{items:[{owner_id:123,id:456,title:'Embed',files:payload.response.items[0].files}]}}));
 const result=await (await handle(request('123_456'),env)).json();
 assert.equal(result.mode,'embed_only');assert.equal(result.files,undefined);
 assert.equal(result.watchUrl,'https://vkvideo.ru/video123_456');
});
test('missing authorized file hosts falls back instead of extracting media',async()=>{
 const result=await (await createHandler(mock())(request('-123_456'),{...env,DIRECT_HOST_ALLOWLIST:''})).json();
 assert.equal(result.mode,'embed_only');assert.equal(result.files,undefined);
});
test('upstream mismatch, API rejection, and exception do not leak secrets',async()=>{
 const handle=createHandler(mock({response:{items:[{owner_id:123,id:456}]}}));
 assert.equal((await handle(request('-123_456'),env)).status,404);
 for(const fn of [mock({error:{error_msg:env.VK_ACCESS_TOKEN}}),mock({response:{items:{find:'malformed'}}}),async()=>{throw Error(env.VK_ACCESS_TOKEN)}]){
  const response=await createHandler(fn)(request('-123_456'),env);assert.equal(response.status,502);
  assert.ok(!(await response.text()).includes(env.VK_ACCESS_TOKEN));
 }
});
test('invalid request and method do not call VK',async()=>{
 const handle=createHandler(async()=>{throw Error('must not fetch')});
 assert.equal((await handle(request('https://example.net/video-123_456'),env)).status,400);
 assert.equal((await handle(request('x'.repeat(2000)),env)).status,413);
 assert.equal((await handle(new Request('https://worker.example/resolve'),env)).status,405);
 assert.equal((await handle(new Request('https://worker.example/health'),{})).status,200);
});
