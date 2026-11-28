package com.ecommerce.product.service;

import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.product.domain.ProductEntity;
import com.ecommerce.product.domain.ProductImageEntity;
import com.ecommerce.product.repository.ProductImageRepository;
import com.ecommerce.product.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class S3ImageService {

    private static final Logger log = LoggerFactory.getLogger(S3ImageService.class);

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp"
    );
    private static final long MAX_FILE_SIZE_BYTES = 10 * 1024 * 1024; // 10MB

    private final S3Presigner presigner;
    private final S3Client s3Client;
    private final ProductRepository productRepository;
    private final ProductImageRepository imageRepository;

    @Value("${aws.s3.bucket-name:${aws.s3.bucket:${AWS_S3_BUCKET:ecommerce-product-images-local}}}")
    private String bucketName;

    @Value("${aws.s3.upload-url-expiration-minutes:15}")
    private int expirationMinutes;

    public S3ImageService(S3Presigner presigner,
                          S3Client s3Client,
                          ProductRepository productRepository,
                          ProductImageRepository imageRepository) {
        this.presigner = presigner;
        this.s3Client = s3Client;
        this.productRepository = productRepository;
        this.imageRepository = imageRepository;
    }

    public record PreSignedUploadDetails(String uploadUrl, String s3Key, long expiresInSeconds) {}

    public PreSignedUploadDetails generatePreSignedUploadUrl(UUID sellerId, UUID productId, String contentType) {
        if (!ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("Unsupported image format. Allowed: " + ALLOWED_CONTENT_TYPES);
        }

        ProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));

        if (!product.getSellerId().equals(sellerId)) {
            throw new IllegalStateException("Only product owner can upload images");
        }

        String extension = contentType.substring(contentType.lastIndexOf('/') + 1);
        String s3Key = String.format("products/%s/%s.%s", productId, UUID.randomUUID(), extension);

        PutObjectRequest putRequest = PutObjectRequest.builder()
                .bucket(bucketName)
                .key(s3Key)
                .contentType(contentType)
                .build();

        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(expirationMinutes))
                .putObjectRequest(putRequest)
                .build();

        PresignedPutObjectRequest presignedPut = presigner.presignPutObject(presignRequest);

        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                ObservabilityMdc.EVENT_ACTION, "product.image_upload.authorized",
                ObservabilityMdc.PRODUCT_ID, productId.toString()))) {
            if (!ObservabilityMdc.isRedactionEnabled() && ObservabilityMdc.isLogPayloads()) {
                log.info("Authorized S3 image upload: productId={} sellerId={} s3Key={} contentType={} uploadUrl={}",
                        productId, sellerId, s3Key, contentType, presignedPut.url());
            } else {
                // In redacted/production mode log object key and metadata only; never log pre-signed uploadUrl
                log.info("Authorized S3 image upload: productId={} sellerId={} s3Key={} contentType={}",
                        productId, sellerId, s3Key, contentType);
            }
        }

        return new PreSignedUploadDetails(
                presignedPut.url().toString(),
                s3Key,
                Duration.ofMinutes(expirationMinutes).toSeconds()
        );
    }
    
    public String generatePreSignedUrlForViewOrDownload(String objectKey) {
        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .build();

        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofDays(7)) // URL expires in 7 days
                .getObjectRequest(getObjectRequest)
                .build();

        PresignedGetObjectRequest presignedRequest = presigner.presignGetObject(presignRequest);
        return presignedRequest.url().toString();
    }

    @Transactional
    public ProductImageEntity confirmUpload(UUID sellerId, UUID productId, String s3Key) {
        ProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));

        if (!product.getSellerId().equals(sellerId)) {
            throw new IllegalStateException("Only product owner can confirm images");
        }

        // Verify object exists in S3 via HeadObject
        HeadObjectResponse head;
        try {
            head = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucketName)
                    .key(s3Key)
                    .build());
        } catch (NoSuchKeyException e) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "product.image_upload.failed",
                    ObservabilityMdc.PRODUCT_ID, productId.toString()))) {
                log.warn("S3 image upload confirmation failed: missing key productId={} s3Key={}", productId, s3Key);
            }
            throw new IllegalArgumentException("Object not found in S3 bucket for key: " + s3Key);
        } catch (RuntimeException e) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "product.image_upload.failed",
                    ObservabilityMdc.PRODUCT_ID, productId.toString()))) {
                log.error("S3 HeadObject check failed: productId={} s3Key={}", productId, s3Key, e);
                ObservabilityMdc.markExceptionLogged(e);
            }
            throw e;
        }

        if (head.contentLength() > MAX_FILE_SIZE_BYTES) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "product.image_upload.failed",
                    ObservabilityMdc.PRODUCT_ID, productId.toString()))) {
                log.warn("S3 image upload rejected due to size: productId={} s3Key={} bytes={}",
                        productId, s3Key, head.contentLength());
            }
            throw new IllegalArgumentException("Image exceeds maximum allowed size of 10MB");
        }

        ProductImageEntity imageEntity = new ProductImageEntity(
                UUID.randomUUID(),
                product,
                s3Key,
                head.contentType(),
                head.contentLength()
        );

        ProductImageEntity saved = imageRepository.save(imageEntity);
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                ObservabilityMdc.EVENT_ACTION, "product.image_upload.completed",
                ObservabilityMdc.PRODUCT_ID, productId.toString()))) {
            log.info("S3 image upload confirmed: productId={} s3Key={} contentType={} bytes={}",
                    productId, s3Key, head.contentType(), head.contentLength());
        }
        return saved;
    }
}
