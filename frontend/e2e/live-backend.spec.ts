import { expect, test } from '@playwright/test';

const RUN_LIVE = process.env['LIVE_E2E'] === '1';

test.describe('Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth)', () => {
  test.skip(!RUN_LIVE, 'Set LIVE_E2E=1 (or run npm run e2e:live) with backend services running.');

  test('executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services', async ({
    page,
  }) => {
    test.setTimeout(120_000);

    const runId = Date.now();
    const sellerUsername = `seller_e2e_${runId}`;
    const buyerUsername = `buyer_e2e_${runId}`;
    const password = `Pass!${runId}Aa`;
    const categoryName = `E2E Gear ${runId}`;
    const productName = `Live Keyboard ${runId}`;

    // 1. Register Seller via UI (in-memory JWT kept intact across SPA navigation)
    await page.goto('/register');
    await page.locator('label', { hasText: 'Seller' }).click();
    await page.getByLabel(/Full name/i).fill(`Seller ${runId}`);
    await page.getByLabel(/Username/i).fill(sellerUsername);
    await page.getByRole('textbox', { name: /Password/i }).fill(password);
    await page.getByRole('button', { name: /Create account/i }).click();

    await expect(page).toHaveURL(/\/seller$/, { timeout: 15_000 });
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Seller Dashboard');

    // Sign out and verify real username/password login
    await page.getByRole('button', { name: /Sign out/i }).click();
    await expect(page).toHaveURL(/\/$/);

    await page
      .getByRole('navigation', { name: 'Primary navigation' })
      .getByRole('link', { name: /Sign in/i })
      .click();
    await expect(page).toHaveURL(/\/login$/);
    await page.getByLabel(/Username/i).fill(sellerUsername);
    await page
      .getByLabel(/Password/i, { exact: false })
      .first()
      .fill(password);
    await page.getByRole('button', { name: /Sign in/i }).click();
    await expect(page).toHaveURL(/\/seller$/, { timeout: 15_000 });

    // 2. Create Category + Product via SPA sidebar navigation
    await page.locator('#seller-sidebar-nav').getByRole('link', { name: 'Create Product' }).click();
    await expect(page).toHaveURL(/\/seller\/products\/new$/);

    await page.getByRole('button', { name: /New category/i }).click();
    await page.getByLabel(/Category Name/i).fill(categoryName);
    await page.getByRole('button', { name: /Save Category/i }).click();
    await expect(page.getByText(/Category created/i)).toBeVisible({ timeout: 10_000 });

    await page.getByLabel(/Product Name/i).fill(productName);
    await page.getByLabel(/Description/i).fill('Live end-to-end verified mechanical keyboard.');
    await page.getByLabel(/Unit Price/i).fill('149.99');
    await page.getByRole('button', { name: /Create Product & Continue/i }).click();

    await expect(page).toHaveURL(/\/seller\/products\/[^/]+\/edit$/, { timeout: 15_000 });
    const productIdMatch = page.url().match(/\/seller\/products\/([^/]+)\/edit$/);
    expect(productIdMatch).toBeTruthy();
    const productId = productIdMatch![1];

    // 3. Initialize Inventory Stock in inventory-service
    await page.getByLabel(/Stock Adjustment Quantity/i).fill('20');
    await page.getByRole('button', { name: /Update Stock/i }).click();
    await expect(page.getByText(/Inventory updated/i)).toBeVisible({ timeout: 10_000 });

    // 4. Test real S3 pre-signed URL upload flow
    const fileInput = page.locator('input[type="file"]');
    await fileInput.setInputFiles({
      name: 'live-keyboard.png',
      mimeType: 'image/png',
      buffer: Buffer.from([137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13]),
    });

    const uploadUrlPromise = page.waitForResponse(
      (res) =>
        res.url().includes(`/api/seller/products/${productId}/images/upload-url`) &&
        res.request().method() === 'POST',
    );
    await page.getByRole('button', { name: /Upload to S3/i }).click();
    const uploadUrlRes = await uploadUrlPromise;
    if (uploadUrlRes.status() === 200) {
      const uploadPayload = (await uploadUrlRes.json()) as { uploadUrl: string; s3Key: string };
      expect(uploadPayload.uploadUrl).toContain('http');
      expect(uploadPayload.s3Key).toContain(productId);

      // Wait for upload outcome (confirmation if S3 CORS permits localhost, or visible error alert)
      await expect(
        page.getByText('Attached Product Images (1)').or(page.getByRole('alert').first()),
      ).toBeVisible({ timeout: 10_000 });
    } else {
      // Backend S3 pre-signer unavailable (e.g. missing AWS credentials/bucket); verify UI surfaces error cleanly
      expect(uploadUrlRes.status()).toBe(500);
      await expect(page.getByText(/Upload failed/i).first()).toBeVisible({ timeout: 10_000 });
    }

    // 5. Verify Seller products & fulfillments pages via sidebar links
    await page.locator('#seller-sidebar-nav').getByRole('link', { name: 'Products' }).click();
    await expect(page).toHaveURL(/\/seller\/products$/);
    await expect(page.getByText(productName)).toBeVisible({ timeout: 10_000 });
    await expect(page.getByText('20', { exact: true }).first()).toBeVisible();

    await page.locator('#seller-sidebar-nav').getByRole('link', { name: 'Fulfillments' }).click();
    await expect(page).toHaveURL(/\/seller\/orders$/);
    await expect(
      page.getByRole('heading', { level: 1, name: 'Seller Fulfillments' }),
    ).toBeVisible();

    // Sign out Seller before Buyer journey
    await page.getByRole('button', { name: /Sign out/i }).click();
    await expect(page).toHaveURL(/\/$/);

    // 6. Register Buyer via UI -> defaults to /products
    await page
      .getByRole('navigation', { name: 'Primary navigation' })
      .getByRole('link', { name: /Create account/i })
      .click();
    await expect(page).toHaveURL(/\/register$/);

    await page.locator('label', { hasText: 'Buyer' }).click();
    await page.getByLabel(/Full name/i).fill(`Buyer ${runId}`);
    await page.getByLabel(/Username/i).fill(buyerUsername);
    await page.getByRole('textbox', { name: /Password/i }).fill(password);
    await page.getByRole('button', { name: /Create account/i }).click();

    await expect(page).toHaveURL(/\/products$/, { timeout: 15_000 });

    // 7. Public Storefront & Product Detail + Cart + Checkout via SPA links
    await expect(page.getByRole('link', { name: productName }).first()).toBeVisible({
      timeout: 15_000,
    });
    await page.getByRole('link', { name: productName }).first().click();

    await expect(page).toHaveURL(new RegExp(`/products/${productId}$`));
    await expect(page.getByRole('heading', { level: 1, name: productName })).toBeVisible({
      timeout: 10_000,
    });
    await expect(page.getByText('20 in stock')).toBeVisible({ timeout: 10_000 });

    await page.getByRole('button', { name: /Add to Cart/i }).click();
    await expect(page.getByText(/Added to cart/i)).toBeVisible({ timeout: 10_000 });

    await page
      .getByRole('navigation', { name: 'Primary navigation' })
      .getByRole('link', { name: /Cart/i })
      .click();
    await expect(page).toHaveURL(/\/cart$/);
    await expect(page.getByText(productName)).toBeVisible({ timeout: 10_000 });

    await page.getByRole('button', { name: /Proceed to Checkout/i }).click();
    await expect(page).toHaveURL(/\/checkout$/);
    await page.getByRole('button', { name: /Place Order/i }).click();

    // 8. Live Order Tracking via Debezium CDC + Kafka + SSE/Polling
    await expect(page).toHaveURL(/\/account\/orders\/[^/]+$/, { timeout: 20_000 });
    const orderId = page.url().split('/').pop()!;

    await expect(page.getByRole('heading', { name: /Order Timeline/i })).toBeVisible({
      timeout: 10_000,
    });
    await expect(page.getByText(productName)).toBeVisible();

    // Verify Order History via SPA link lists the newly placed order
    await page
      .getByRole('complementary', { name: 'Buyer account navigation' })
      .getByRole('link', { name: 'Order History' })
      .click();
    await expect(page).toHaveURL(/\/account\/orders$/);
    await expect(page.getByText(new RegExp(`Order #${orderId.slice(0, 8)}`))).toBeVisible({
      timeout: 10_000,
    });
  });
});
