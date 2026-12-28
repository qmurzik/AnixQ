const assert=require('node:assert/strict');
const fs=require('node:fs'), vm=require('node:vm');
const html=fs.readFileSync(require('node:path').join(__dirname,'../index.html'),'utf8');
const script=fs.readFileSync(require('node:path').join(__dirname,'../room.js'),'utf8');
function launch(invite) {
    const nodes=new Map(), listeners={}, sockets=[];
    function element(){return {hidden:false,value:'',children:[],textContent:'',classList:{add(){},remove(){},toggle(){}},style:{},appendChild(n){this.children.push(n)},addEventListener(n,f){this[n]=f}}}
    const document={getElementById(id){if(!nodes.has(id))nodes.set(id,element());return nodes.get(id)},querySelector:()=>({content:'https://31.77.157.42:8443'}),createElement:element,createTextNode:t=>t};
    class WS{
        static OPEN=1;static CLOSING=2;
        constructor(url){this.url=url;this.readyState=0;this.sent=[];sockets.push(this);}
        send(data){this.sent.push(JSON.parse(data))}
        close(code=1000){this.readyState=3;this.onclose?.({code});}
    }
    const context=vm.createContext({document,window:{addEventListener:(name,fn)=>listeners[name]=fn},location:{hash:'#'+invite},navigator:{onLine:true},WebSocket:WS,URL,crypto:require('node:crypto').webcrypto,
        localStorage:{getItem:()=>'',setItem(){}},setTimeout:()=>1,clearTimeout(){},setInterval:()=>1,clearInterval(){},console});
    vm.runInContext(script,context);
    return {nodes,sockets};
}
const old=launch('abcde12345');assert.equal(old.nodes.get('watchWeb').hidden,true);assert.equal(old.sockets.length,0);
const invite='a'.repeat(32), current=launch(invite);
current.nodes.get('watchWeb').click();const ws=current.sockets[0];assert.equal(ws.url,'wss://31.77.157.42:8443/v1/rooms/live');
ws.readyState=1;ws.onopen();assert.equal(ws.sent[0].type,'hello');assert.equal(ws.sent[0].room,invite);assert.equal(ws.sent[0].mode,'join');assert.match(ws.sent[0].member,/^web-[0-9a-f]{32}$/);
ws.onmessage({data:JSON.stringify({type:'ready',room:invite,host:false})});assert.equal(ws.sent[1].type,'join');
current.nodes.get('resync').click();assert.equal(ws.sent.at(-1).type,'join');
assert.ok(ws.sent.every(m=>m.type==='hello'||m.type==='join'));
assert.doesNotMatch(script,/public.cloud.shiftr|broker\.emqx|broker\.hivemq|m\.stream|m\.kodik/);
ws.onmessage({data:JSON.stringify({type:'state',from:'tv-host',name:'Host',slug:'sample',titleName:'Sample',episodeId:42,episodeNumber:'1',teamId:9,playing:true,position:5,rate:1,team:'Local',sentAt:Date.now()/1000})});
assert.match(current.nodes.get('title').textContent,/Sample/);
ws.onclose({code:1006});assert.equal(current.nodes.get('sync').textContent,'Связь потеряна');
const busy=launch(invite);busy.nodes.get('watchWeb').click();const ws2=busy.sockets[0];ws2.readyState=1;ws2.onopen();
ws2.onmessage({data:JSON.stringify({type:'error',error:'member_in_use'})});assert.doesNotMatch(busy.nodes.get('connText').textContent,/Комната недоступна|завершена/);
const revoked=launch(invite);revoked.nodes.get('watchWeb').click();const ws3=revoked.sockets[0];ws3.onclose({code:4004});
assert.equal(revoked.nodes.get('connText').textContent,'Комната недоступна');
assert.match(html,/script-src 'self'/);assert.doesNotMatch(script,/cdn\.jsdelivr\.net/);assert.match(script,/\.\/vendor\/hls-1\.5\.17\.min\.js/);
console.log('AnixQ ID web room checks PASS');
