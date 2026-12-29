import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DatabaseSync } from 'node:sqlite';
import { webcrypto } from 'node:crypto';
import { BudgetStore } from './budget.mjs';
globalThis.crypto ||= webcrypto;
function makeBudget() {
  const db=new DatabaseSync(':memory:');
  const sql={exec(query,...args){
    const statement=db.prepare(query);let rows=[];
    if(/^SELECT/i.test(query)) rows=statement.all(...args);else statement.run(...args);
    return {toArray(){return rows}};
  }};
  const storage={sql,transactionSync(f){db.exec('BEGIN');try{const result=f();db.exec('COMMIT');return result;}catch(e){db.exec('ROLLBACK');throw e;}}};
  return {store:new BudgetStore({storage}, {globalNeurons:40,ipNeurons:12,globalRequests:600,ipRequests:120,ipMinute:12}),db};
}
const ip='a'.repeat(64), key='b'.repeat(64);
test('lease deduplicates pending, one inference counted, cache keyed and stale expired',()=>{
  const {store,db}=makeBudget();
  const first=store.begin(ip,key,1);assert.ok(first.lease);assert.equal(store.begin(ip,key,1).status,409);
  assert.equal(store.finish(key,'wrong','перевод'),false);
  assert.equal(store.finish(key,first.lease,'перевод'),true);
  assert.equal(store.begin(ip,key,1).cached,'перевод');
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,1);
  store.clearExpired(Date.now()+3_700_000);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM cache').get().n,0);
});
test('failed jobs count, per-IP AI cap enforced across minute windows',()=>{
  const {store,db}=makeBudget();for(let i=0;i<12;i++){
    const unique=i.toString(16).padStart(64,'0');
    const r=store.begin(ip,unique,1);assert.equal(r.status,200);assert.equal(store.finish(unique,r.lease,null),true);
  }
  db.exec('UPDATE ip SET minute_count=0');
  assert.equal(store.begin(ip,key,1).status,429);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,12);
});
test('global AI cap enforced across IPs',()=>{
  const {store,db}=makeBudget();for(let i=0;i<40;i++){
    const unique=i.toString(16).padStart(64,'0');
    const r=store.begin(unique,unique,1);assert.equal(r.status,200);store.finish(unique,r.lease,null);
  }
  assert.equal(store.begin(ip,key,1).status,429);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,40);
});

test('weighted reservations count long inputs, not merely each request',()=>{
  const {store,db}=makeBudget();
  const first=store.begin(ip,key,8);assert.ok(first.lease);
  const tooBig='c'.repeat(64);
  assert.equal(store.begin(ip,tooBig,5).status,429);
  assert.equal(store.begin(ip,tooBig,4).status,200);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,12);
});

test('provider exhaustion blocks new jobs but serves a prior cached result',()=>{
  const {store}=makeBudget();const first=store.begin(ip,key,1);store.finish(key,first.lease,'перевод');
  store.stopUntilTomorrow();
  assert.equal(store.begin(ip,key,1).cached,'перевод');
  assert.equal(store.begin(ip,'c'.repeat(64),1).status,429);
});

test('successful provider usage settles both counters atomically, ceil and at least one',()=>{
  const {store,db}=makeBudget();
  const first=store.begin(ip,key,10);assert.ok(first.lease);
  const c='c'.repeat(64);
  assert.equal(store.begin(ip,c,4).status,429);
  assert.equal(store.finish(key,first.lease,null,5.42),true);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,6);
  assert.equal(db.prepare('SELECT ai FROM ip').get().ai,6);
  const second=store.begin(ip,c,6);assert.ok(second.lease);
  assert.equal(store.finish(c,second.lease,null,0),true);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,7);
  assert.equal(db.prepare('SELECT ai FROM ip').get().ai,7);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM reservation').get().n,0);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM cache').get().n,0); // OCR success never stores result.
});
test('failed or missing/invalid usage never refunds, stale/wrong leases cannot settle twice',()=>{
  for(const actual of [undefined,null,NaN,Infinity,-1,'0',10_001]){
    const {store,db}=makeBudget();const first=store.begin(ip,key,8);assert.ok(first.lease);
    assert.equal(store.finish(key,'wrong',null,1),false);
    assert.equal(db.prepare('SELECT ai FROM day').get().ai,8);
    assert.equal(store.finish(key,first.lease,null,actual),true);
    assert.equal(db.prepare('SELECT ai FROM day').get().ai,8);
    assert.equal(db.prepare('SELECT ai FROM ip').get().ai,8);
    assert.equal(store.finish(key,first.lease,null,1),false);
    assert.equal(db.prepare('SELECT ai FROM day').get().ai,8);
  }
  const {store,db}=makeBudget();const active=store.begin(ip,key,8);
  db.exec('UPDATE pending SET expires=0');
  assert.equal(store.finish(key,active.lease,null,1),false);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,8);
  store.clearExpired();
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM reservation').get().n,0);
});
test('greater actual usage debits extra and prevents further calls when it exceeds cap',()=>{
  const {store,db}=makeBudget();const first=store.begin(ip,key,4);
  assert.equal(store.finish(key,first.lease,'перевод',12.1),true);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,13);
  assert.equal(db.prepare('SELECT ai FROM ip').get().ai,13);
  assert.equal(store.begin(ip,'c'.repeat(64),1).status,429);
});
test('old deployment pending lease without reservation never receives refund',()=>{
  const {store,db}=makeBudget();const first=store.begin(ip,key,8);
  db.exec('DELETE FROM reservation');
  assert.equal(store.finish(key,first.lease,'перевод',1),true);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,8);
});
test('settlement from previous UTC day cannot credit today or another IP',()=>{
  const {store,db}=makeBudget();const first=store.begin(ip,key,8);
  db.exec("UPDATE reservation SET date='2000-01-01'");
  assert.equal(store.finish(key,first.lease,null,1),true);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,8);
  assert.equal(db.prepare('SELECT ai FROM ip').get().ai,8);
});
test('failed second counter update rolls back settlement and lease consumption',()=>{
  const {store,db}=makeBudget();const first=store.begin(ip,key,8);
  db.exec("CREATE TRIGGER forbid_ip_update BEFORE UPDATE OF ai ON ip BEGIN SELECT RAISE(ABORT,'test rollback'); END");
  assert.throws(()=>store.finish(key,first.lease,null,1));
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,8);
  assert.equal(db.prepare('SELECT ai FROM ip').get().ai,8);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM pending').get().n,1);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM reservation').get().n,1);
});

test('repeated OCR success settles each inference but does not cache text or frame',()=>{
  const {store,db}=makeBudget();
  const first=store.begin(ip,key,10);
  assert.equal(store.finish(key,first.lease,null,2.1),true);
  const next=store.begin(ip,key,8);
  assert.ok(next.lease);assert.equal(next.cached,undefined);
  assert.equal(store.finish(key,next.lease,null,2.1),true);
  assert.equal(db.prepare('SELECT ai FROM day').get().ai,6);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM cache').get().n,0);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM reservation').get().n,0);
  assert.equal(db.prepare('SELECT COUNT(*) AS n FROM pending').get().n,0);
});
