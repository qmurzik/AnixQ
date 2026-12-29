import { dayKey } from './handler.mjs';

// Conservative separate OCR quota alongside the existing release-note translation service.
// Cloudflare Free account-level Workers AI quota remains the hard cap. Do not upgrade billing.
// All calls, including a failed/timeout inference, count towards the quota.
// Budget reserves estimated neurons before inference, then settles verified provider usage. A separate account-wide Free
// limit still applies across Workers. Clamp configurable limits so a config mistake cannot
// allocate all available AI usage to this beta at the expense of the release-note service.
const DEFAULT_CAPS = {globalNeurons: 4000, ipNeurons: 1200, globalRequests: 1800, ipRequests: 500, ipMinute: 20};
const cap=(value,fallback,max)=>Number.isInteger(Number(value))&&Number(value)>0?Math.min(Number(value),max):fallback;
const KEY = /^[a-f0-9]{64}$/;
export function settledUnits(value){
  // The documented account Free cap is 10,000. Values outside this bound are
  // not credible for a single successful Free inference; retain the estimate.
  if(typeof value!=='number'||!Number.isFinite(value)||value<0||value>10_000)return null;
  return Math.max(1,Math.ceil(value));
}
export class BudgetStore {
  constructor(ctx, overrides = {}) {
    this.ctx=ctx;
    this.limits = {
      globalNeurons: cap(overrides.globalNeurons,DEFAULT_CAPS.globalNeurons,4000),
      ipNeurons: cap(overrides.ipNeurons,DEFAULT_CAPS.ipNeurons,1200),
      globalRequests: cap(overrides.globalRequests,DEFAULT_CAPS.globalRequests,1800),
      ipRequests: cap(overrides.ipRequests,DEFAULT_CAPS.ipRequests,500),
      ipMinute: cap(overrides.ipMinute,DEFAULT_CAPS.ipMinute,20)
    };
    this.sql=ctx.storage.sql;
    this.sql.exec('CREATE TABLE IF NOT EXISTS day (date TEXT PRIMARY KEY, requests INTEGER NOT NULL, ai INTEGER NOT NULL)');
    this.sql.exec('CREATE TABLE IF NOT EXISTS ip (date TEXT NOT NULL, key TEXT NOT NULL, requests INTEGER NOT NULL, ai INTEGER NOT NULL, minute INTEGER NOT NULL, minute_count INTEGER NOT NULL, PRIMARY KEY(date,key))');
    this.sql.exec('CREATE TABLE IF NOT EXISTS cache (key TEXT PRIMARY KEY, translated TEXT NOT NULL, expires INTEGER NOT NULL)');
    this.sql.exec('CREATE TABLE IF NOT EXISTS provider_stop (date TEXT PRIMARY KEY)');
    this.sql.exec('CREATE TABLE IF NOT EXISTS pending (key TEXT PRIMARY KEY, lease TEXT NOT NULL, expires INTEGER NOT NULL)');
    // Separate additive table preserves existing deployment and prior inflight leases.
    this.sql.exec('CREATE TABLE IF NOT EXISTS reservation (key TEXT PRIMARY KEY, lease TEXT NOT NULL, date TEXT NOT NULL, ip TEXT NOT NULL, units INTEGER NOT NULL)');
  }
  begin(ipKey, key, units) {
    if (!KEY.test(ipKey)||!KEY.test(key)||!Number.isInteger(units)||units<1||units>400) return {status:400};
    const now=Date.now(), day=dayKey(now), minute=Math.floor(now/60_000);
    const retryDay=Math.max(60, Math.ceil((Date.parse(day+'T00:00:00Z')+86400_000-now)/1000));
    return this.ctx.storage.transactionSync(()=>{
      this.sql.exec('DELETE FROM day WHERE date<>?', day);
      this.sql.exec('DELETE FROM provider_stop WHERE date<>?', day);
      this.sql.exec('DELETE FROM ip WHERE date<>?', day);
      this.sql.exec('DELETE FROM cache WHERE expires<=?', now);
      this.sql.exec('DELETE FROM pending WHERE expires<=?', now);
      this.sql.exec('DELETE FROM reservation WHERE NOT EXISTS (SELECT 1 FROM pending WHERE pending.key=reservation.key AND pending.lease=reservation.lease)');
      const q=this.sql.exec('SELECT * FROM day WHERE date=?',day).toArray()[0]||{requests:0,ai:0};
      const r=this.sql.exec('SELECT * FROM ip WHERE date=? AND key=?',day,ipKey).toArray()[0]||{requests:0,ai:0,minute,minute_count:0};
      const mc=r.minute===minute?r.minute_count:0;
      if(q.requests>=this.limits.globalRequests||r.requests>=this.limits.ipRequests)return {status:429,retry:retryDay};
      if(mc>=this.limits.ipMinute)return {status:429,retry:60};
      this.sql.exec('INSERT INTO day(date,requests,ai) VALUES(?,?,?) ON CONFLICT(date) DO UPDATE SET requests=excluded.requests',day,q.requests+1,q.ai);
      this.sql.exec('INSERT INTO ip(date,key,requests,ai,minute,minute_count) VALUES(?,?,?,?,?,?) ON CONFLICT(date,key) DO UPDATE SET requests=excluded.requests,minute=excluded.minute,minute_count=excluded.minute_count',day,ipKey,r.requests+1,r.ai,minute,mc+1);
      const hit=this.sql.exec('SELECT translated FROM cache WHERE key=?',key).toArray()[0];
      if(hit)return {status:200,cached:hit.translated};
      if(this.sql.exec('SELECT key FROM pending WHERE key=?',key).toArray().length)return {status:409,retry:5};
      if(this.sql.exec('SELECT date FROM provider_stop WHERE date=?',day).toArray().length || q.ai+units>this.limits.globalNeurons||r.ai+units>this.limits.ipNeurons)return {status:429,retry:retryDay};
      const lease=crypto.randomUUID();
      this.sql.exec('UPDATE day SET ai=ai+? WHERE date=?',units,day);
      this.sql.exec('UPDATE ip SET ai=ai+? WHERE date=? AND key=?',units,day,ipKey);
      this.sql.exec('INSERT INTO pending (key,lease,expires) VALUES(?,?,?)',key,lease,now+30_000);
      this.sql.exec('INSERT INTO reservation (key,lease,date,ip,units) VALUES(?,?,?,?,?)',key,lease,day,ipKey,units);
      return {status:200,lease};
    });
  }
  finish(key,lease,text,actualNeurons) {
    if(!KEY.test(key)||typeof lease!=='string')return false;
    const now=Date.now();
    return this.ctx.storage.transactionSync(()=>{
      const row=this.sql.exec('SELECT lease FROM pending WHERE key=? AND expires>?',key,now).toArray()[0];
      if(row?.lease!==lease)return false;
      const reservation=this.sql.exec('SELECT date,ip,units FROM reservation WHERE key=? AND lease=?',key,lease).toArray()[0];
      const actual=settledUnits(actualNeurons);
      if(reservation&&actual!==null){
        const {date,ip,units}=reservation;
        // Never credit a different accounting day or partially settle a lease.
        const q=this.sql.exec('SELECT ai FROM day WHERE date=?',date).toArray()[0];
        const r=this.sql.exec('SELECT ai FROM ip WHERE date=? AND key=?',date,ip).toArray()[0];
        if(q&&r&&q.ai>=units&&r.ai>=units){
          const delta=actual-units;
          this.sql.exec('UPDATE day SET ai=ai+? WHERE date=?',delta,date);
          this.sql.exec('UPDATE ip SET ai=ai+? WHERE date=? AND key=?',delta,date,ip);
        }
      }
      this.sql.exec('DELETE FROM reservation WHERE key=? AND lease=?',key,lease);
      this.sql.exec('DELETE FROM pending WHERE key=?',key);
      if(typeof text==='string'&&text.length<=3200){
        this.sql.exec('INSERT INTO cache(key,translated,expires) VALUES(?,?,?) ON CONFLICT(key) DO UPDATE SET translated=excluded.translated,expires=excluded.expires',key,text,now+3_600_000);
        this.sql.exec('DELETE FROM cache WHERE key IN (SELECT key FROM cache ORDER BY expires DESC LIMIT -1 OFFSET 128)');
      }
      return true;
    });
  }
  stopUntilTomorrow() {
    this.sql.exec('INSERT OR IGNORE INTO provider_stop(date) VALUES(?)', dayKey());
  }
  clearExpired(now = Date.now()) {
    this.sql.exec('DELETE FROM cache WHERE expires<=?',now);
    this.sql.exec('DELETE FROM pending WHERE expires<=?',now);
    this.sql.exec('DELETE FROM reservation WHERE NOT EXISTS (SELECT 1 FROM pending WHERE pending.key=reservation.key AND pending.lease=reservation.lease)');
    this.sql.exec('DELETE FROM ip WHERE date<>?', dayKey(now));
    this.sql.exec('DELETE FROM day WHERE date<>?', dayKey(now));
    return this.sql.exec('SELECT MIN(expires) AS next FROM cache').toArray()[0]?.next || null;
  }
}

