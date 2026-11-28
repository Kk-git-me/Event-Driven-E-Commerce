# Amazon S3 Architecture & Configuration Guide

As mandated in [`AGENTS.md`](file:///var/My/java-project/AGENTS.md) (Sections 4 & 7), **Amazon S3 is a real AWS dependency**.
Local emulators such as MinIO or LocalStack must **never** be used.

---

## 1. Direct Upload Architecture via Pre-Signed URLs

To ensure scalability and low latency, browser clients upload large product images directly to S3.
The backend never proxies image payload bytes.

```mermaid
sequenceDiagram
    autonumber
    actor Seller as Seller (Browser)
    participant Gateway as API Gateway
    participant ProductService as Product Service
    participant S3 as Amazon S3

    Seller->>Gateway: POST /api/seller/products/{productId}/images/upload-url<br/>(fileName, contentType, byteSize)
    Gateway->>ProductService: Forward request (with JWT)
    ProductService->>ProductService: Validate seller owns product,<br/>validate contentType (e.g. image/jpeg, image/png) & size <= 10MB
    ProductService->>S3: Generate Pre-Signed PUT URL (valid 15 mins)
    ProductService-->>Seller: { "uploadUrl": "https://s3.amazonaws.com/...", "key": "products/{productId}/..." }
    Seller->>S3: PUT https://s3.amazonaws.com/... (Image binary bytes)
    S3-->>Seller: 200 OK (ETag header)
    Seller->>Gateway: POST /api/seller/products/{productId}/images/confirm<br/>(key, eTag)
    Gateway->>ProductService: Forward confirmation
    ProductService->>S3: HeadObject to verify object exists & matches size
    ProductService->>ProductService: Persist product_images record with S3 key
    ProductService-->>Seller: 201 Created
```

---

## 2. AWS Bucket & IAM Configuration

### 2.1 Bucket Policy
Create an Amazon S3 bucket with:
- **Default Encryption**: SSE-S3 (`AES256`) or SSE-KMS.
- **Block Public Access**: Enabled. Objects are accessed through pre-signed GET URLs or Amazon CloudFront CDN.
- **CORS Configuration**:
  ```json
  [
    {
      "AllowedHeaders": ["*"],
      "AllowedMethods": ["PUT", "HEAD"],
      "AllowedOrigins": ["http://localhost:3000", "https://*.ecommerce.internal"],
      "ExposeHeaders": ["ETag"]
    }
  ]
  ```

### 2.2 IAM Policy
The IAM user or role attached to the `product-service` must be scoped strictly to the product images prefix:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Sid": "AllowProductImagePreSignedUploads",
      "Effect": "Allow",
      "Action": [
        "s3:PutObject",
        "s3:GetObject",
        "s3:DeleteObject"
      ],
      "Resource": "arn:aws:s3:::ecommerce-*-product-images/products/*"
    },
    {
      "Sid": "AllowBucketVerification",
      "Effect": "Allow",
      "Action": [
        "s3:ListBucket"
      ],
      "Resource": "arn:aws:s3:::ecommerce-*-product-images",
      "Condition": {
        "StringLike": {
          "s3:prefix": ["products/*"]
        }
      }
    }
  ]
}
```

---

## 3. Local Development Credentials & Provider Chain

The application uses the standard AWS SDK v2 `DefaultCredentialsProvider`:
1. Environment variables (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_REGION`).
2. AWS Credentials profile (`~/.aws/credentials`).
3. IAM Instance Profile / ECS Task Role in production.

For local development:
- Supply AWS credentials in `infra/docker/.env` or export them in your shell.
- Never commit actual AWS credentials or secrets to Git.

---

## 4. Custom Endpoint Overrides (Local Development)

The AWS SDK v2 configuration supports custom endpoint overrides via `AWS_ENDPOINT_URL` and `AWS_S3_PATH_STYLE_ACCESS_ENABLED`:

```bash
export AWS_ACCESS_KEY_ID=test
export AWS_SECRET_ACCESS_KEY=test
export AWS_DEFAULT_REGION=us-east-1
export AWS_ENDPOINT_URL=http://localhost:4566
```

When `AWS_ENDPOINT_URL` is configured, `S3Config` sets `endpointOverride(URI)` and path-style access. When unset, it routes directly to standard Amazon S3.
