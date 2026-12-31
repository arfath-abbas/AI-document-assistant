import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { Usage } from '@core/api/models';
import { UsageApi } from '@core/api/usage/usage-api';
import { UsageStore } from './usage-store';

function usage(changes: Partial<Usage> = {}): Usage {
  return {
    questionsAsked: 4,
    questionsPerDay: 30,
    demoQuotaUsedUp: false,
    documents: 2,
    documentsMax: 10,
    resetsAt: '2027-01-02T00:00:00Z',
    ...changes,
  };
}

describe('UsageStore', () => {
  let get: ReturnType<typeof vi.fn>;
  let store: UsageStore;

  beforeEach(() => {
    get = vi.fn(() => of(usage()));
    TestBed.configureTestingModule({ providers: [UsageStore, { provide: UsageApi, useValue: { get } }] });
    store = TestBed.inject(UsageStore);
  });

  it('knows nothing until loaded, then what is left', () => {
    expect(store.questionsLeft()).toBeNull();
    expect(store.questionsBlocked()).toBeNull();
    expect(store.documentsMax()).toBe(10);

    store.refresh();

    expect(store.questionsLeft()).toBe(26);
    expect(store.questionsBlocked()).toBeNull();
  });

  it('says why no more questions can be asked today', () => {
    get.mockReturnValue(of(usage({ questionsAsked: 30 })));
    store.refresh();
    expect(store.questionsLeft()).toBe(0);
    expect(store.questionsBlocked()).toContain('30 questions today');

    get.mockReturnValue(of(usage({ demoQuotaUsedUp: true })));
    store.refresh();
    expect(store.questionsBlocked()).toContain('used up for everyone');
  });

  it('keeps the last known usage when refreshing fails', () => {
    store.refresh();
    get.mockReturnValue(throwError(() => new Error('offline')));
    store.refresh();

    expect(store.questionsLeft()).toBe(26);
  });
});
