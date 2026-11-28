# ADR 006: Direct-to-Amazon S3 Uploads via Pre-signed URLs

## Context
Product image uploads can be several megabytes in size. Routing binary payloads through the microservices tier consumes network bandwidth, memory, and CPU.

## Decision
Use real Amazon S3 with AWS SDK for Java v2 (`software.amazon.awssdk:s3`). Never use MinIO or LocalStack emulators:
1. Seller requests an upload ticket: `POST /api/products/{id}/images/upload-url`.
2. Backend validates seller ownership, file size, and MIME type, then generates a short-lived (15 min) pre-signed PUT URL using `S3Presigner`.
3. Browser uploads directly to Amazon S3.
4. Seller confirms upload: `POST /api/products/{id}/images/confirm`. Backend verifies object metadata via `HeadObject` before associating the image reference.

## Consequences
- Application servers handle zero binary image streaming overhead.
- Direct-to-cloud uploads with strict AWS IAM and least-privilege scoping.
