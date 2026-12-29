import { DurableObject } from 'cloudflare:workers';
import { handle } from './handler.mjs';
import { handleOcr } from './ocr.mjs';
import { BudgetStore } from './budget.mjs';

export class FrameBudget extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.budget = new BudgetStore(ctx, {
      globalNeurons: env.FRAME_GLOBAL_NEURONS, ipNeurons: env.FRAME_IP_NEURONS,
      globalRequests: env.FRAME_GLOBAL_REQUESTS, ipRequests: env.FRAME_IP_REQUESTS,
      ipMinute: env.FRAME_IP_MINUTE
    });
  }
  begin(ipKey, key, units) { return this.budget.begin(ipKey, key, units); }
  stopUntilTomorrow() { this.budget.stopUntilTomorrow(); }
  async finish(key, lease, translated, actualNeurons) {
    const ok = this.budget.finish(key, lease, translated, actualNeurons);
    if (ok && translated) await this.ensureCleanup();
    return ok;
  }
  async ensureCleanup() {
    // Successful output expires even if this Worker isn't requested again.
    const next = this.budget.clearExpired();
    const alarmAt = await this.ctx.storage.getAlarm();
    if (next !== null && (alarmAt === null || alarmAt > next))
      await this.ctx.storage.setAlarm(next);
  }
  async alarm() { await this.ensureCleanup(); }
}
export default {
  fetch(request, env) {
    return new URL(request.url).pathname === '/v1/frame-ocr'
      ? handleOcr(request, env) : handle(request, env);
  }
};
