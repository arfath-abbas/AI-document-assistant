import { expect, test } from '@playwright/test';
import { ask, expectAccessible, signUp, uploadTerms } from './support/app';

test('on a phone, one pane at a time with a switcher', async ({ page }) => {
  await signUp(page, 'phone');
  const switcher = page.getByRole('navigation', { name: 'Show' });
  await expect(switcher).toBeVisible();

  await switcher.getByRole('button', { name: 'Library' }).click();
  await uploadTerms(page);
  await switcher.getByRole('button', { name: 'Conversation' }).click();
  await ask(page, 'What is the late payment fee?');
  await expect(page.locator('app-chat-turn .answer-text')).toContainText('45 days');

  await page.locator('app-chat-turn a.cite').first().click();
  await expect(switcher.getByRole('button', { name: 'Source' })).toHaveAttribute('aria-pressed', 'true');
  await expect(page.locator('app-pdf-page .mark').first()).toBeVisible();
  await expect(page.locator('app-chat-turn')).toBeHidden();
  await expectAccessible(page, 'the source on a phone');

  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  expect(overflow, 'nothing wider than the screen').toBeLessThanOrEqual(0);
});
