import { Injectable, computed, inject, signal } from '@angular/core';
import { UsageApi } from '@core/api/usage/usage-api';
import { Usage } from '@core/api/models';

/** Until the server has said: the documented defaults. */
const DEFAULT_DOCUMENTS_MAX = 10;

/**
 * The free demo's limits and what the user has used of them, for showing what's left and
 * disabling what can't be done. The server enforces the limits either way.
 */
@Injectable()
export class UsageStore {
  private readonly api = inject(UsageApi);

  readonly usage = signal<Usage | null>(null);

  /** Questions the user may still ask today; null until known. */
  readonly questionsLeft = computed(() => {
    const usage = this.usage();
    return usage ? Math.max(0, usage.questionsPerDay - usage.questionsAsked) : null;
  });

  readonly documentsMax = computed(() => this.usage()?.documentsMax ?? DEFAULT_DOCUMENTS_MAX);

  /** Why no question can be asked today, or null if one can. */
  readonly questionsBlocked = computed(() => {
    const usage = this.usage();
    if (!usage) {
      return null;
    }
    if (usage.demoQuotaUsedUp) {
      return "Today's free demo quota is used up for everyone. Please try again tomorrow; it resets at midnight UTC.";
    }
    if (this.questionsLeft() === 0) {
      return `You've asked ${usage.questionsPerDay} questions today, the most for one person on this free demo. You can ask again after midnight UTC.`;
    }
    return null;
  });

  refresh(): void {
    this.api.get().subscribe({
      next: (usage) => this.usage.set(usage),
      error: () => undefined, // only informative; the limits are enforced by the server anyway
    });
  }
}
