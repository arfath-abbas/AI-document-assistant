import { expect, test } from '@playwright/test';
import { signUp, uploadTerms } from './support/app';

test("one user never sees another user's documents", async ({ browser }) => {
  const alice = await (await browser.newContext()).newPage();
  await signUp(alice, 'alice');
  await uploadTerms(alice);
  const listed = alice.waitForResponse((r) => r.url().endsWith('/api/documents') && r.request().method() === 'GET');
  await alice.reload();
  const [aliceDocument] = (await (await listed).json()) as { id: string }[];

  const bob = await (await browser.newContext()).newPage();
  // Bob's own access token, taken from one of his app's requests
  const tokenSeen = bob.waitForRequest((r) => r.url().includes('/api/') && !!r.headers()['authorization']);
  await signUp(bob, 'bob');
  const bobToken = (await tokenSeen).headers()['authorization'];

  await expect(bob.getByText('No documents yet')).toBeVisible();
  for (const path of [`/api/documents/${aliceDocument.id}`, `/api/documents/${aliceDocument.id}/file`]) {
    const response = await bob.request.get(path, { headers: { Authorization: bobToken } });
    expect(response.status(), path).toBe(404);
  }
  const answer = await bob.request.post('/api/questions', {
    headers: { Authorization: bobToken },
    data: { question: 'When are invoices due?', documentIds: [aliceDocument.id] },
  });
  expect(await answer.json()).toMatchObject({ found: false, citations: [] });

  const withoutToken = await bob.request.get('/api/documents');
  expect(withoutToken.status()).toBe(401);
});
