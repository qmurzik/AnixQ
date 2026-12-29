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
