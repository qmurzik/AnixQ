const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const path=require('node:path');
const html=fs.readFileSync(path.join(__dirname,'../index.html'),'utf8');
const script=html.match(/<script>([\s\S]*?)<\/script>/)[1].split("if (location.protocol === 'http:' && !location.hash) startLocal();")[0];
let endpoint='https://accounts.example:8443';
const document={querySelector:()=>({content:endpoint}),querySelectorAll:()=>[],getElementById:()=>({})};
const context=vm.createContext({document,TextEncoder,TextDecoder,URL});
new vm.Script(script).runInContext(context);
assert.equal(context.accountEndpoint(),endpoint);
for (const value of ['http://accounts.example','https://u:p@accounts.example','https://accounts.example?token=1','https://accounts.example/path','https://anixq-id.invalid']) {
    endpoint=value;assert.throws(()=>context.accountEndpoint());
}
assert.equal(JSON.stringify(context.browserCommand('toggle','desktop')),JSON.stringify({cmd:'toggle',kind:'command'}));
assert.equal(JSON.stringify(context.browserCommand('seek:254','tv')),JSON.stringify({cmd:'seekTo',to:254}));
assert.equal(context.browserCommand('fullscreen','tv'),null);
assert.equal(context.normalizeAccountState({state:'idle'},'tv').ready,false);
assert.equal(context.normalizeAccountState({kind:'ack',id:'123'},'desktop'),null);
assert.equal(context.normalizeAccountState({kind:'state',playback:{ready:true}},'desktop').ready,true);
assert.equal(context.normalizeAccountState({state:'paused',pos:100,dur:200,hasNext:true},'tv').position,100);
assert.doesNotMatch(html,/public\.cloud\.shiftr|startInternet|mqttString/);
assert.match(html,/await request\('\/v1\/logout'/);
console.log('Remote account helpers PASS');
