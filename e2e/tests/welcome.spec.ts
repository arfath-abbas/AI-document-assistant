import { expect, test } from '@playwright/test';
import { expectAccessible } from './support/app';

test('visitors see what the app does and can sign in through Keycloak', async ({ page }) => {
  await page.goto('/');

  await expect(page).toHaveURL(/\/welcome$/);
  await expect(page.getByRole('heading', { level: 2 })).toContainText('exactly where');
  await expect(page.getByText("please don't upload anything private")).toBeVisible();
  await expectAccessible(page, 'the welcome page');

  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/realms\/docassist\/protocol\/openid-connect\/auth\?.*code_challenge_method=S256/);
});

test('the welcome page is accessible in the dark theme too', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.goto('/welcome');

  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  await expectAccessible(page, 'the welcome page (dark)');
});

test('with the login service unreachable, visitors get a clear message, and can retry', async ({ page }) => {
  await page.route('**/realms/**', (route) => route.abort());
  await page.goto('/');

  await expect(page.getByRole('heading', { name: 'The demo is offline right now' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'See the project on GitHub' })).toBeVisible();
  await expectAccessible(page, 'the offline notice');

  await page.unroute('**/realms/**'); // the server is back
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(page).toHaveURL(/\/welcome$/);
  await expect(page.getByRole('heading', { level: 2 })).toContainText('exactly where');
});