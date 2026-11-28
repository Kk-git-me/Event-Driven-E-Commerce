import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

const PUBLIC_ROUTES = [
  { path: '/', title: /Home — Aurelia Commerce/, heading: 'Aurelia Commerce' },
  { path: '/products', title: /Catalogue — Aurelia Commerce/, heading: 'Product Catalogue' },
  { path: '/login', title: /Sign In — Aurelia Commerce/, heading: 'Sign in to your account' },
  {
    path: '/register',
    title: /Create Account — Aurelia Commerce/,
    heading: 'Create your account',
  },
  { path: '/access-denied', title: /Access Denied — Aurelia Commerce/, heading: 'Access denied' },
];

test.describe('Storefront Public Routes, Guards & Accessibility', () => {
  test.beforeEach(async ({ page }) => {
    await page.route('**/api/products/categories', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([
          {
            id: 'cat-1',
            name: 'Peripherals',
            slug: 'peripherals',
            description: 'Keyboards and mice',
            createdAt: '2026-01-01T00:00:00Z',
          },
        ]),
      });
    });

    await page.route('**/api/products?*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          content: [
            {
              id: 'prod-1',
              sellerId: 'seller-1',
              categoryId: 'cat-1',
              categoryName: 'Peripherals',
              name: 'Keychron Q1 Mechanical Keyboard',
              description: 'CNC aluminum wireless mechanical keyboard.',
              price: 199.0,
              status: 'ACTIVE',
              imageKeys: [],
              createdAt: '2026-01-01T00:00:00Z',
            },
          ],
          page: { totalElements: 1, totalPages: 1, number: 0, size: 12 },
        }),
      });
    });
  });

  for (const route of PUBLIC_ROUTES) {
    test(`renders ${route.path} cleanly without console errors or axe violations`, async ({
      page,
    }) => {
      const consoleErrors: string[] = [];
      page.on('console', (msg) => {
        if (msg.type() === 'error') {
          consoleErrors.push(msg.text());
        }
      });

      await page.setViewportSize({ width: 1280, height: 800 });
      await page.goto(route.path);
      await expect(page).toHaveTitle(route.title);
      await expect(page.getByRole('heading', { level: 1, name: route.heading })).toBeVisible();

      const hasOverflow = await page.evaluate(
        () => document.documentElement.scrollWidth > window.innerWidth,
      );
      expect(hasOverflow).toBe(false);

      const axeResults = await new AxeBuilder({ page })
        .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
        .analyze();
      expect(axeResults.violations).toEqual([]);
      expect(consoleErrors).toEqual([]);
    });
  }

  test('redirects unauthenticated /account and /seller visitors to /login', async ({ page }) => {
    await page.goto('/account');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Faccount/);

    await page.goto('/seller');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Fseller/);
  });

  test('mobile navigation collapses cleanly and navigates to catalogue', async ({ page }) => {
    await page.setViewportSize({ width: 375, height: 812 });
    await page.goto('/');

    const hasOverflow = await page.evaluate(
      () => document.documentElement.scrollWidth > window.innerWidth,
    );
    expect(hasOverflow).toBe(false);

    const toggleBtn = page.getByRole('button', { name: 'Toggle navigation menu' });
    await expect(toggleBtn).toBeVisible();
    await toggleBtn.click();
    await expect(page.locator('#public-mobile-nav')).toBeVisible();
    await page.locator('#public-mobile-nav').getByRole('link', { name: 'Catalogue' }).click();
    await expect(page).toHaveURL(/\/products$/);
  });

  test('renders branded 404 page on unknown routes', async ({ page }) => {
    await page.goto('/does-not-exist');
    await expect(page.getByRole('heading', { level: 1, name: 'Page not found' })).toBeVisible();
    await page.getByRole('link', { name: /Back to storefront/i }).click();
    await expect(page).toHaveURL(/\/$/);
  });
});
