package com.ecommerce.product.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class S3ConfigTest {

    @Test
    @DisplayName("Should create S3Client and S3Presigner with custom endpoint override and path style access")
    void testCustomEndpointOverride() {
        S3Config config = new S3Config();
        ReflectionTestUtils.setField(config, "region", "us-east-1");
        ReflectionTestUtils.setField(config, "endpoint", "http://localhost:4566");
        ReflectionTestUtils.setField(config, "pathStyleAccessEnabled", true);

        S3Client client = config.s3Client();
        assertNotNull(client);
        client.close();

        S3Presigner presigner = config.s3Presigner();
        assertNotNull(presigner);
        presigner.close();
    }
}
