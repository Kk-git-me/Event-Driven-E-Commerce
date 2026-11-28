# API Contracts: Event-Driven E-Commerce Platform

All requests pass through the API Gateway on port `8080`. The Gateway forwards verified user identity headers (`X-User-Id`, `X-User-Role`, `X-User-Name`) downstream.

---

## 1. Identity Service (`/api/auth`, `/api/users`)

### Register Account
`POST /api/auth/register`
```json
{
  "name": "Jane Doe",
  "username": "janedoe",
  "password": "SecretPassword123!",
  "userType": "BUYER" // or "SELLER"
}
```
**Response (201 Created):**
```json
{
  "id": "c0a80123-0000-0000-0000-000000000001",
  "name": "Jane Doe",
  "username": "janedoe",
  "userType": "BUYER",
  "createdAt": "2026-11-26T18:00:00Z"
}
```

### Login
`POST /api/auth/login`
```json
{
  "username": "janedoe",
  "password": "SecretPassword123!"
}
```
**Response (200 OK):**
```json
{
  "accessToken": "eyJhbGciOi...",
  "refreshToken": "7f8b9c...",
  "tokenType": "Bearer",
  "expiresIn": 900,
  "userId": "c0a80123-0000-0000-0000-000000000001",
  "userType": "BUYER",
  "name": "Jane Doe"
}
```

### Token Refresh
`POST /api/auth/refresh`
```json
{
  "refreshToken": "7f8b9c..."
}
```

### User Profile
`GET /api/users/me`
*Requires `Authorization: Bearer <token>`*

---

## 2. Product Service (`/api/products`, `/api/seller/products`)

### Browse Products
`GET /api/products?page=0&size=20`

### Get Product by ID
`GET /api/products/{productId}`

### Create Product (Seller only)
`POST /api/products`
*Headers: `X-User-Id`, `X-User-Role: SELLER`*
```json
{
  "categoryId": "c0a80123-1111-0000-0000-000000000001",
  "title": "Ultra Wireless Headphones",
  "description": "Noise-cancelling over-ear headphones",
  "price": 199.99
}
```

### Request Image Upload Pre-signed URL (Amazon S3)
`POST /api/products/{productId}/images/upload-url`
*Headers: `X-User-Id`, `X-User-Role: SELLER`*
```json
{
  "fileName": "headphone-side.jpg",
  "contentType": "image/jpeg",
  "fileSize": 1048576
}
```
**Response (200 OK):**
```json
{
  "uploadUrl": "https://ecommerce-product-images-local.s3.us-east-1.amazonaws.com/products/.../headphone-side.jpg?X-Amz-Signature=...",
  "s3Key": "products/.../headphone-side.jpg",
  "expiresInSeconds": 900
}
```

### Confirm Image Upload
`POST /api/products/{productId}/images/confirm`
```json
{
  "s3Key": "products/.../headphone-side.jpg",
  "fileName": "headphone-side.jpg",
  "contentType": "image/jpeg",
  "fileSize": 1048576
}
```

---

## 3. Cart Service (`/api/cart`)

### Get Cart
`GET /api/cart`
*Headers: `X-User-Id`*

### Add Item to Cart
`POST /api/cart/items`
```json
{
  "productId": "c0a80123-2222-0000-0000-000000000001",
  "quantity": 2
}
```

### Update Item Quantity
`PUT /api/cart/items/{productId}`
```json
{
  "quantity": 3
}
```

### Remove Item from Cart
`DELETE /api/cart/items/{productId}`

### Clear Cart
`DELETE /api/cart`

---

## 4. Order Service (`/api/orders`, `/api/seller`)

### Create / Checkout Order
`POST /api/orders`
*Headers: `X-User-Id`, `Idempotency-Key: <unique-uuid>`*
```json
{
  "items": [
    {
      "productId": "c0a80123-2222-0000-0000-000000000001",
      "sellerId": "c0a80123-3333-0000-0000-000000000001",
      "productName": "Ultra Wireless Headphones",
      "unitPrice": 199.99,
      "quantity": 2
    }
  ]
}
```
**Response (201 Created):**
```json
{
  "id": "c0a80123-4444-0000-0000-000000000001",
  "buyerId": "c0a80123-0000-0000-0000-000000000001",
  "status": "PENDING",
  "totalAmount": 399.98,
  "idempotencyKey": "order-key-1234",
  "createdAt": "2026-11-26T18:15:00Z",
  "items": [...]
}
```

### Get Order Details
`GET /api/orders/{orderId}`

### Get Order Tracking Timeline
`GET /api/orders/{orderId}/tracking`

### Real-Time Live Order Tracking (SSE Stream)
`GET /api/orders/{orderId}/events`
*Accept: `text/event-stream`*
Emits SSE events in real-time as Order Saga transitions occur:
`event: ORDER_STATUS_CHANGED`
`data: {"orderId":"...","status":"CONFIRMED","message":"Payment successfully completed","timestamp":"..."}`

---

## 5. Inventory Service (`/api/inventory`)

### Adjust / Initialize Stock
`POST /api/inventory/stock`
```json
{
  "productId": "c0a80123-2222-0000-0000-000000000001",
  "quantity": 50
}
```

### Query Stock
`GET /api/inventory/{productId}`

---

## 6. Payment Service (`/api/payments`)

### Charge Payment Attempt
`POST /api/payments/charge`
```json
{
  "orderId": "c0a80123-4444-0000-0000-000000000001",
  "amount": 399.98,
  "currency": "USD",
  "idempotencyKey": "order-payment-c0a80123-4444-0000-0000-000000000001"
}
```

### Provider Webhook Ingestion
`POST /api/payments/webhook`
*Headers: `X-Signature: <hmac-sha256-hex>`, `X-Webhook-Event-Id: <uuid>`*
```json
{
  "orderId": "c0a80123-4444-0000-0000-000000000001",
  "eventType": "PAYMENT_SUCCESS",
  "providerPaymentId": "sandbox_ch_98765"
}
```

---

## 7. Notification Service (`/api/notifications`)

### List Notifications for Recipient
`GET /api/notifications/recipient/{recipient}`
