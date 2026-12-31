import AxeBuilder from '@axe-core/playwright';
import { Page, expect } from '@playwright/test';
import { fileURLToPath } from 'node:url';

export const TERMS_PDF = fileURLToPath(new URL('../../fixtures/northwind-terms.pdf', import.meta.url));

export interface Account {
  username: string;
  password: string;
}

/** Signs up a new user through Keycloak's own registration page and lands in the app. */
export async function signUp(page: Page, name = 'reader'): Promise<Account> {
  // e2e- prefix: easy to find (and delete) in a local Keycloak
  const username = `e2e-${name}-${Date.now()}-${Math.floor(Math.random() * 10_000)}`;
  const password = 'e2e-password-123';
  await page.goto('/');
  await expect(page).toHaveURL(/\/welcome$/);
  await page.getByRole('button', { name: 'Create an account' }).click();
  await page.locator('#username').fill(username);
  await page.locator('#email').fill(`${username}@example.test`);
  await page.locator('#firstName').fill('E2E');
  await page.locator('#lastName').fill(name);
  await page.locator('#password').fill(password);
  await page.locator('#password-confirm').fill(password);
  await page.getByRole('button', { name: 'Register' }).click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
  await expect(page).toHaveURL(/localhost:4201\/$/);
  return { username, password };
}

/** Uploads the test PDF and waits until it's searchable. */
export async function uploadTerms(page: Page): Promise<void> {
  await page.locator('app-document-panel input[type=file]').setInputFiles(TERMS_PDF);
  await expect(page.locator('app-document-item').filter({ hasText: 'northwind-terms.pdf' })).toContainText('2 pages', {
    timeout: 60_000,
  });
}

export async function ask(page: Page, question: string): Promise<void> {
  await page.getByLabel('Your question').fill(question);
  await page.getByRole('button', { name: 'Ask', exact: true }).click();
}

/** No WCAG 2.2 A/AA problems that axe can detect on the current screen. */
export async function expectAccessible(page: Page, screen: string): Promise<void> {
  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  const problems = results.violations.map(
    (v) => `${v.id} (${v.impact}): ${v.help}\n    ${v.nodes.map((n) => n.target.join(' ')).join('\n    ')}`,
  );
  expect(problems, `accessibility problems on ${screen}`).toEqual([]);
}
