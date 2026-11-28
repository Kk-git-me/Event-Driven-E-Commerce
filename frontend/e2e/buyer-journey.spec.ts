import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

const BUYER_USER = {
  id: '11111111-1111-1111-1111-111111111111',
  name: 'Alex Rivera',
  username: 'alex123',
  email: null,
  userType: 'BUYER',
  authProvider: 'LOCAL',
};

const SAMPLE_PRODUCT = {
  id: '22222222-2222-2222-2222-222222222222',
  sellerId: '33333333-3333-3333-3333-333333333333',
  categoryId: '44444444-4444-4444-4444-444444444444',
  categoryName: 'Electronics',
  name: 'Studio Noise-Cancelling Headphones',
  description: 'Wireless acoustic headphones crafted for clear focus.',
  price: 249.0,
  status: 'ACTIVE',
  imageKeys: [],
  createdAt: '2026-01-10T10:00:00Z',
};

const ORDER_ID = '55555555-5555-5555-5555-555555555555';

test.describe('Buyer End-to-End Checkout & Live SSE Tracking', () => {
  test('signs in as buyer, adds product to cart, checks out, and tracks SSE status updates', async ({
    page,
  }) => {
    let cartItems: Record<string, { productId: string; quantity: number; addedAt: string }> = {};
    let currentOrderStatus = 'PENDING';

    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'buyer-jwt-access',
          refreshToken: 'buyer-jwt-refresh',
          tokenType: 'Bearer',
          expiresInMs: 900000,
          user: BUYER_USER,
        }),
      });
    });

    await page.route('**/api/products/categories', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([
          {
            id: SAMPLE_PRODUCT.categoryId,
            name: SAMPLE_PRODUCT.categoryName,
            slug: 'electronics',
            description: 'Audio gear',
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
          content: [SAMPLE_PRODUCT],
          page: { totalElements: 1, totalPages: 1, number: 0, size: 12 },
        }),
      });
    });

    await page.route(`**/api/products/${SAMPLE_PRODUCT.id}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(SAMPLE_PRODUCT),
      });
    });

    await page.route(`**/api/inventory/${SAMPLE_PRODUCT.id}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 'inv-1',
          productId: SAMPLE_PRODUCT.id,
          availableQuantity: 15,
          reservedQuantity: 0,
          updatedAt: '2026-01-10T10:00:00Z',
        }),
      });
    });

    await page.route('**/api/cart/items', async (route) => {
      const payload = route.request().postDataJSON() as { productId: string; quantity: number };
      cartItems[payload.productId] = { ...payload, addedAt: '2026-01-15T12:00:00Z' };
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          buyerId: BUYER_USER.id,
          items: cartItems,
          updatedAt: '2026-01-15T12:00:00Z',
        }),
      });
    });

    await page.route('**/api/cart', async (route) => {
      if (route.request().method() === 'DELETE') {
        cartItems = {};
        await route.fulfill({ status: 204 });
        return;
      }
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          buyerId: BUYER_USER.id,
          items: cartItems,
          updatedAt: '2026-01-15T12:00:00Z',
        }),
      });
    });

    await page.route('**/api/orders', async (route) => {
      if (route.request().method() === 'POST') {
        await route.fulfill({
          status: 201,
          contentType: 'application/json',
          body: JSON.stringify({
            id: ORDER_ID,
            buyerId: BUYER_USER.id,
            totalAmount: 249.0,
            status: 'PENDING',
            idempotencyKey: route.request().headers()['idempotency-key'] ?? 'idem-1',
            items: [
              {
                id: 'oi-1',
                productId: SAMPLE_PRODUCT.id,
                sellerId: SAMPLE_PRODUCT.sellerId,
                productName: SAMPLE_PRODUCT.name,
                unitPrice: 249.0,
                quantity: 1,
              },
            ],
            fulfillments: [{ id: 'ff-1', sellerId: SAMPLE_PRODUCT.sellerId, status: 'PENDING' }],
            createdAt: '2026-01-15T12:00:00Z',
          }),
        });
        return;
      }

      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([]),
      });
    });

    await page.route(`**/api/orders/${ORDER_ID}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: ORDER_ID,
          buyerId: BUYER_USER.id,
          totalAmount: 249.0,
          status: currentOrderStatus,
          idempotencyKey: 'idem-1',
          items: [
            {
              id: 'oi-1',
              productId: SAMPLE_PRODUCT.id,
              sellerId: SAMPLE_PRODUCT.sellerId,
              productName: SAMPLE_PRODUCT.name,
              unitPrice: 249.0,
              quantity: 1,
            },
          ],
          fulfillments: [{ id: 'ff-1', sellerId: SAMPLE_PRODUCT.sellerId, status: 'PENDING' }],
          createdAt: '2026-01-15T12:00:00Z',
        }),
      });
    });

    await page.route(`**/api/orders/${ORDER_ID}/tracking`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          orderId: ORDER_ID,
          currentStatus: currentOrderStatus,
          timeline: [
            {
              fromStatus: null,
              toStatus: 'PENDING',
              reason: 'Order created and outbox event queued',
              timestamp: '2026-01-15T12:00:00Z',
            },
            ...(currentOrderStatus === 'CONFIRMED'
              ? [
                  {
                    fromStatus: 'PAYMENT_PENDING',
                    toStatus: 'CONFIRMED',
                    reason: 'Payment completed via sandbox provider',
                    timestamp: '2026-01-15T12:00:05Z',
                  },
                ]
              : []),
          ],
        }),
      });
    });

    await page.route(`**/api/orders/${ORDER_ID}/events`, async (route) => {
      currentOrderStatus = 'CONFIRMED';
      const ssePayload =
        'event: CONNECTED\ndata: {"orderId":"' +
        ORDER_ID +
        '","message":"Live tracking connected","timestamp":"2026-01-15T12:00:01Z"}\n\n' +
        'event: ORDER_STATUS_CHANGED\ndata: {"orderId":"' +
        ORDER_ID +
        '","status":"CONFIRMED","message":"Order confirmed after payment","timestamp":"2026-01-15T12:00:05Z"}\n\n';
      await route.fulfill({
        status: 200,
        contentType: 'text/event-stream',
        body: ssePayload,
      });
    });

    await page.goto('/login');
    await page.getByLabel(/Username/i).fill('alex123');
    await page
      .getByLabel(/Password/i, { exact: false })
      .first()
      .fill('StrongPass123!');
    await page.getByRole('button', { name: /Sign in/i }).click();

    await expect(page).toHaveURL(/\/products$/);

    await page.getByRole('link', { name: SAMPLE_PRODUCT.name }).first().click();
    await expect(page).toHaveURL(new RegExp(`/products/${SAMPLE_PRODUCT.id}$`));
    await expect(page.getByText('15 in stock')).toBeVisible();
    await page.getByRole('button', { name: /Add to Cart/i }).click();

    await page
      .getByRole('navigation', { name: 'Primary navigation' })
      .getByRole('link', { name: /Cart/i })
      .click();
    await expect(page).toHaveURL(/\/cart$/);
    await expect(page.getByText(SAMPLE_PRODUCT.name)).toBeVisible();
    await page.getByRole('button', { name: /Proceed to Checkout/i }).click();

    await expect(page).toHaveURL(/\/checkout$/);
    await page.getByRole('button', { name: /Place Order/i }).click();

    await expect(page).toHaveURL(new RegExp(`/account/orders/${ORDER_ID}$`));
    await expect(page.getByText('Order confirmed after payment')).toBeVisible();
    await expect(page.getByText('Confirmed').first()).toBeVisible();

    const axeResults = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
      .analyze();
    expect(axeResults.violations).toEqual([]);
  });
});
