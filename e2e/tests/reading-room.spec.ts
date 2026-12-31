import { expect, test } from '@playwright/test';
import { ask, expectAccessible, signUp, uploadTerms } from './support/app';

test('upload a PDF, ask, check the source, and remove it again', async ({ page }) => {
  await signUp(page);
  await expect(page.getByText('No documents yet')).toBeVisible();
  await expectAccessible(page, 'the empty reading room');

  await uploadTerms(page);
  await expect(page.getByText('1 of 10 documents')).toBeVisible();

  // The answer streams in, cites page 2, and the citation opens the page with the passage marked
  await ask(page, 'When are invoices due?');
  const turn = page.locator('app-chat-turn').last();
  await expect(turn.locator('.answer-text')).toContainText('due within 45 days');
  const source = turn.getByRole('button', { name: /northwind-terms\.pdf\s*p\.\s*2/ });
  await expect(source).toBeVisible();
  await expect(page.getByText('29 of 30 questions left today')).toBeVisible();
  await expect(page.getByText('Answer complete, with 1 source.')).toBeAttached(); // for screen readers

  await turn.locator('a.cite').first().click();
  const viewer = page.getByRole('complementary', { name: 'Source' });
  await expect(viewer.getByRole('heading', { name: 'northwind-terms.pdf' })).toBeFocused();
  await expect(viewer.locator('.pager')).toContainText('page 2 of 2');
  await expect(viewer.locator('app-pdf-page .mark').first()).toBeVisible();
  await expect(viewer.locator('app-pdf-page .note')).toHaveCount(0);
  await expect(source).toHaveAttribute('aria-pressed', 'true');
  await expectAccessible(page, 'the reading room with a source open');

  await viewer.getByRole('button', { name: 'Previous' }).click();
  await expect(viewer.locator('.pager')).toContainText('page 1 of 2');
  await expect(viewer.locator('app-pdf-page .mark')).toHaveCount(0);
  await viewer.getByRole('button', { name: 'Back to the cited page 2' }).click();
  await expect(viewer.locator('app-pdf-page .mark').first()).toBeVisible();

  await page.keyboard.press('Escape');
  await expect(viewer).toBeHidden();

  // A question the document can't answer
  await ask(page, 'What is the best pineapple pizza?');
  await expect(page.locator('app-chat-turn').last()).toContainText("couldn't find the answer");

  page.once('dialog', (dialog) => dialog.accept());
  await page.getByRole('button', { name: 'Remove northwind-terms.pdf' }).click();
  await expect(page.getByText('No documents yet')).toBeVisible();
});

test('the sample PDF comes with questions to try', async ({ page }) => {
  await signUp(page, 'sampler');

  await page.locator('.intro').getByRole('button', { name: 'Try a sample PDF' }).click();
  await expect(page.locator('app-document-item')).toContainText('36 pages', { timeout: 60_000 });
  await page.getByRole('button', { name: 'What is spear phishing?' }).click();

  await expect(page.locator('app-chat-turn .answer-text')).toContainText('According to your document');
  await expect(page.locator('app-chat-turn .sources button').first()).toContainText('FTC - Protecting Personal Information');
});

test('the theme can be switched and is remembered', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'light' });
  await signUp(page, 'night-reader');

  await page.getByRole('button', { name: 'Night theme' }).click();
  await expect(page.getByRole('button', { name: 'Day theme' })).toBeVisible();
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  await expectAccessible(page, 'the reading room (dark)');

  await page.reload();
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
});
