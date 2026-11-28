package com.ecommerce.product.service;

import com.ecommerce.product.domain.ProductEntity;
import com.ecommerce.product.domain.ProductImageEntity;
import com.ecommerce.product.domain.ProductStatus;
import com.ecommerce.product.repository.ProductImageRepository;
import com.ecommerce.product.repository.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class S3ImageServiceTest {

    private S3Presigner presigner;
    private S3Client s3Client;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ProductImageRepository imageRepository;

    private S3ImageService s3ImageService;

    private UUID sellerId;
    private UUID productId;
    private ProductEntity product;

    @BeforeEach
    void setUp() {
        presigner = S3Presigner.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
                .build();

        s3Client = (S3Client) Proxy.newProxyInstance(
                S3Client.class.getClassLoader(),
                new Class<?>[]{S3Client.class},
                (proxy, method, args) -> {
                    if ("headObject".equals(method.getName()) && args != null && args.length > 0) {
                        HeadObjectRequest req = (HeadObjectRequest) args[0];
                        if (req.key().contains("missing")) {
                            throw NoSuchKeyException.builder().message("Object not found").build();
                        }
                        return HeadObjectResponse.builder()
                                .contentType("image/png")
                                .contentLength(1024L)
                                .build();
                    }
                    if ("close".equals(method.getName())) {
                        return null;
                    }
                    return null;
                }
        );

        s3ImageService = new S3ImageService(presigner, s3Client, productRepository, imageRepository);
        ReflectionTestUtils.setField(s3ImageService, "bucketName", "test-bucket");
        ReflectionTestUtils.setField(s3ImageService, "expirationMinutes", 15);

        sellerId = UUID.randomUUID();
        productId = UUID.randomUUID();
        product = new ProductEntity(productId, sellerId, null, "Item", "Desc", BigDecimal.TEN, ProductStatus.ACTIVE);
    }

    @AfterEach
    void tearDown() {
        if (presigner != null) {
            presigner.close();
        }
    }

    @Test
    @DisplayName("Should generate pre-signed upload URL for valid owner and content type")
    void shouldGeneratePreSignedUrl() {
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));

        var details = s3ImageService.generatePreSignedUploadUrl(sellerId, productId, "image/png");

        assertNotNull(details);
        assertNotNull(details.uploadUrl());
        assertTrue(details.uploadUrl().contains("test-bucket"));
        assertTrue(details.s3Key().startsWith("products/" + productId + "/"));
        assertTrue(details.s3Key().endsWith(".png"));
        assertEquals(900, details.expiresInSeconds());
    }

    @Test
    @DisplayName("Should reject invalid image content type")
    void shouldRejectInvalidContentType() {
        assertThrows(IllegalArgumentException.class, () ->
                s3ImageService.generatePreSignedUploadUrl(sellerId, productId, "application/pdf"));
    }

    @Test
    @DisplayName("Should confirm upload when object exists in S3")
    void shouldConfirmUpload() {
        String s3Key = "products/" + productId + "/img.png";
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));
        when(imageRepository.save(any(ProductImageEntity.class))).thenAnswer(i -> i.getArgument(0));

        ProductImageEntity result = s3ImageService.confirmUpload(sellerId, productId, s3Key);

        assertNotNull(result);
        assertEquals(s3Key, result.getS3Key());
        assertEquals(1024L, result.getSizeBytes());
    }

    @Test
    @DisplayName("Should fail confirmation if object not found in S3")
    void shouldFailWhenObjectNotFound() {
        String s3Key = "products/" + productId + "/missing.png";
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));

        assertThrows(IllegalArgumentException.class, () ->
                s3ImageService.confirmUpload(sellerId, productId, s3Key));
    }
}
