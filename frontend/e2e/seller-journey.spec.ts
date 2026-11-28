import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

const SELLER_USER = {
  id: '33333333-3333-3333-3333-333333333333',
  name: 'Merchant Studio',
  username: 'seller_pro',
  email: null,
  userType: 'SELLER',
  authProvider: 'LOCAL',
};

const CREATED_PRODUCT_ID = '77777777-7777-7777-7777-777777777777';

test.describe('Seller End-to-End Product, S3 Upload & Fulfillment Flow', () => {
  test('signs in as seller, creates product, adjusts stock, uploads directly to S3, and inspects orders', async ({
    page,
  }) => {
    let createdProduct = {
      id: CREATED_PRODUCT_ID,
      sellerId: SELLER_USER.id,
      categoryId: 'cat-desk',
      categoryName: 'Desk Gear',
      name: 'Aluminum Laptop Riser',
      description: 'Anodized ergonomic riser',
      price: 79.5,
      status: 'ACTIVE',
      imageKeys: [] as string[],
      createdAt: '2026-01-12T08:00:00Z',
    };

    let s3PutCalledWithoutAuth = false;

    await page.route('**/api/auth/login', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          accessToken: 'seller-jwt-access',
          refreshToken: 'seller-jwt-refresh',
          tokenType: 'Bearer',
          expiresInMs: 900000,
          user: SELLER_USER,
        }),
      });
    });

    await page.route('**/api/products/categories', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([
          {
            id: 'cat-desk',
            name: 'Desk Gear',
            slug: 'desk-gear',
            description: 'Workstation accessories',
            createdAt: '2026-01-01T00:00:00Z',
          },
        ]),
      });
    });

    await page.route('**/api/seller/products', async (route) => {
      if (route.request().method() === 'POST') {
        await route.fulfill({
          status: 201,
          contentType: 'application/json',
          body: JSON.stringify(createdProduct),
        });
        return;
      }

      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([createdProduct]),
      });
    });

    await page.route(`**/api/products/${CREATED_PRODUCT_ID}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(createdProduct),
      });
    });

    await page.route(`**/api/inventory/${CREATED_PRODUCT_ID}`, async (route) => {
      await route.fulfill({ status: 404, contentType: 'application/json', body: '{}' });
    });

    await page.route('**/api/inventory/stock', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 'inv-new',
          productId: CREATED_PRODUCT_ID,
          availableQuantity: 25,
          reservedQuantity: 0,
          updatedAt: '2026-01-12T08:05:00Z',
        }),
      });
    });

    await page.route(
      `**/api/seller/products/${CREATED_PRODUCT_ID}/images/upload-url`,
      async (route) => {
        await route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            uploadUrl:
              'https://ecommerce-local.s3.us-east-1.amazonaws.com/products/riser.png?X-Amz-Signature=sig',
            s3Key: 'products/77777777/riser.png',
            expiresInSeconds: 900,
          }),
        });
      },
    );

    await page.route('https://ecommerce-local.s3.us-east-1.amazonaws.com/**', async (route) => {
      const headers = route.request().headers();
      s3PutCalledWithoutAuth = !headers['authorization'] && !headers['x-correlation-id'];
      await route.fulfill({ status: 200 });
    });

    await page.route(
      `**/api/seller/products/${CREATED_PRODUCT_ID}/images/confirm`,
      async (route) => {
        createdProduct = { ...createdProduct, imageKeys: ['products/77777777/riser.png'] };
        await route.fulfill({ status: 201 });
      },
    );

    let fulfillmentRecord = {
      id: 'ff-99999999-aaaa-bbbb-cccc-000000000001',
      sellerId: SELLER_USER.id,
      status: 'PENDING',
      createdAt: '2026-01-14T11:00:00Z',
      updatedAt: '2026-01-14T11:02:00Z',
      order: { id: 'ord-12345678', status: 'CONFIRMED' },
      items: [
        {
          id: 'fi-1',
          quantity: 1,
          orderItem: {
            id: 'oi-1',
            productId: CREATED_PRODUCT_ID,
            productName: 'Aluminum Laptop Riser',
            unitPrice: 79.5,
            quantity: 1,
          },
        },
      ],
    };

    await page.route('**/api/seller/orders', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([fulfillmentRecord]),
      });
    });

    await page.route('**/api/seller/fulfillments/*/accept', async (route) => {
      fulfillmentRecord = {
        ...fulfillmentRecord,
        status: 'PROCESSING',
        order: { id: 'ord-12345678', status: 'PROCESSING' },
      };
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(fulfillmentRecord),
      });
    });

    await page.route('**/api/seller/fulfillments/*/ship', async (route) => {
      fulfillmentRecord = {
        ...fulfillmentRecord,
        status: 'SHIPPED',
        order: { id: 'ord-12345678', status: 'SHIPPED' },
      };
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(fulfillmentRecord),
      });
    });

    await page.route('**/api/seller/fulfillments/*/deliver', async (route) => {
      fulfillmentRecord = {
        ...fulfillmentRecord,
        status: 'DELIVERED',
        order: { id: 'ord-12345678', status: 'DELIVERED' },
      };
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(fulfillmentRecord),
      });
    });

    await page.goto('/login');
    await page.getByLabel(/Username/i).fill('seller_pro');
    await page
      .getByLabel(/Password/i, { exact: false })
      .first()
      .fill('StrongPass123!');
    await page.getByRole('button', { name: /Sign in/i }).click();

    await expect(page).toHaveURL(/\/seller$/);

    await page.locator('#seller-sidebar-nav').getByRole('link', { name: 'Create Product' }).click();
    await expect(page).toHaveURL(/\/seller\/products\/new$/);
    await page.getByLabel(/Category/i).selectOption('cat-desk');
    await page.getByLabel(/Product Name/i).fill('Aluminum Laptop Riser');
    await page.getByLabel(/Description/i).fill('Anodized ergonomic riser');
    await page.getByLabel(/Unit Price/i).fill('79.50');
    await page.getByRole('button', { name: /Create Product & Continue/i }).click();

    await expect(page).toHaveURL(new RegExp(`/seller/products/${CREATED_PRODUCT_ID}/edit$`));

    await page.getByLabel(/Stock Adjustment Quantity/i).fill('25');
    await page.getByRole('button', { name: /Update Stock/i }).click();
    await expect(page.getByText('25').first()).toBeVisible();

    const fileInput = page.locator('input[type="file"]');
    await fileInput.setInputFiles({
      name: 'riser.png',
      mimeType: 'image/png',
      buffer: Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    });

    await page.getByRole('button', { name: /Upload to S3/i }).click();
    await expect(page.getByText('Attached Product Images (1)')).toBeVisible();
    expect(s3PutCalledWithoutAuth).toBe(true);

    await page.locator('#seller-sidebar-nav').getByRole('link', { name: 'Fulfillments' }).click();
    await expect(page).toHaveURL(/\/seller\/orders$/);
    await expect(page.getByText(/Fulfillment #ff-99999/)).toBeVisible();

    await page.getByRole('button', { name: /Accept Fulfillment/i }).click();
    await page.getByLabel(/Carrier/i).fill('UPS');
    await page.getByLabel(/Tracking Number/i).fill('TRK-123');
    await page.getByRole('button', { name: /Mark as Shipped/i }).click();
    await page.getByRole('button', { name: /Mark as Delivered/i }).click();
    await expect(page.getByText('Delivered').first()).toBeVisible();

    const axeResults = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
      .analyze();
    expect(axeResults.violations).toEqual([]);
  });
});
