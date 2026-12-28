const { chromium } = require('playwright');
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
(async()=>{
 const browser=await chromium.launch({...(process.env.CHROMIUM?{executablePath:process.env.CHROMIUM}:{}),args:['--no-sandbox']});
 try{
 const page=await browser.newPage();
 const origin='https://qmurzik.github.io/AnixQ/room/';
 const room='0123456789abcdef0123456789abcdef';
 const messages=[];let server;
 await page.route(origin+'**',route=>{
  const name=new URL(route.request().url()).pathname.split('/room/')[1]||'index.html';
  const file=path.join(__dirname,'..',name);
  return route.fulfill({path:file,contentType:name.endsWith('.js')?'application/javascript':'text/html'});
 });
 await page.routeWebSocket('wss://31.77.157.42:8443/v1/rooms/live',ws=>{
  server=ws;
  ws.onMessage(raw=>{
   const m=JSON.parse(raw);messages.push(m);
   if(m.type==='hello'){
    ws.send(JSON.stringify({type:'ready',host:false,room,host_online:true,server_time:Date.now()/1000}));
    ws.send(JSON.stringify({type:'state',from:'test-host',name:'Host',sentAt:Date.now()/1000,episodeId:1,titleName:'Synthetic title',team:'Test provider',episodeNumber:1,position:0,playing:false}));
   }
  });
 });
 await page.goto(origin+'#'+room);
 await page.locator('#watchWeb').click();
 await page.locator('#title').filter({hasText:'Synthetic title'}).waitFor();
 assert.equal(messages[0].room,room);
 assert.match(messages[0].member,/^web-[0-9a-f]{32}$/);
 assert.equal(messages[0].mode,'join');
 assert.equal(messages[0].session,undefined);
 await page.locator('#chatInput').fill('hello');
 await page.locator('#chatInput').press('Enter');
 await page.locator('#chatList').getByText('hello').waitFor();
 assert.deepEqual(messages.find(x=>x.type==='chat'),{type:'chat',text:'hello'});
 server.close({code:4004,reason:'expired'});
 await page.locator('#chatInput:disabled').waitFor();
 assert.match(await page.locator('#wait').innerText(),/истекла/);
 await page.goto(origin+'#legacy-room');
 await page.reload();
 assert.equal(await page.locator('#watchWeb').isVisible(),false);
 assert.match(await page.locator('#introText').innerText(),/Старая ссылка/);
 console.log('Browser room CSP/hello/chat/terminal/legacy PASS');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exit(1)});
