package com.ecommerce.product.web;

import com.ecommerce.product.service.ProductService;
import com.ecommerce.product.service.S3ImageService;
import com.ecommerce.product.web.dto.CreateProductRequest;
import com.ecommerce.product.web.dto.ProductResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/seller/products")
public class SellerProductController {

    private final ProductService productService;
    private final S3ImageService s3ImageService;

    public SellerProductController(ProductService productService, S3ImageService s3ImageService) {
        this.productService = productService;
        this.s3ImageService = s3ImageService;
    }

    @PostMapping
    public ResponseEntity<ProductResponse> createProduct(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @Valid @RequestBody CreateProductRequest request) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        ProductResponse response = productService.createProduct(sellerId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{productId}")
    public ResponseEntity<ProductResponse> updateProduct(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID productId,
            @Valid @RequestBody CreateProductRequest request) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        ProductResponse response = productService.updateProduct(sellerId, productId, request);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{productId}")
    public ResponseEntity<Void> deleteProduct(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID productId) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        productService.deleteProduct(sellerId, productId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<List<ProductResponse>> listSellerProducts(
            @RequestHeader("X-User-Id") String sellerIdHeader) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        return ResponseEntity.ok(productService.listSellerProducts(sellerId));
    }

    @PostMapping("/{productId}/images/upload-url")
    public ResponseEntity<S3ImageService.PreSignedUploadDetails> getUploadUrl(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID productId,
            @RequestBody Map<String, String> body) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        String contentType = body.getOrDefault("contentType", "image/jpeg");
        var details = s3ImageService.generatePreSignedUploadUrl(sellerId, productId, contentType);
        return ResponseEntity.ok(details);
    }

    @PostMapping("/{productId}/images/confirm")
    public ResponseEntity<Void> confirmImageUpload(
            @RequestHeader("X-User-Id") String sellerIdHeader,
            @PathVariable UUID productId,
            @RequestBody Map<String, String> body) {
        UUID sellerId = UUID.fromString(sellerIdHeader);
        String s3Key = body.get("s3Key");
        s3ImageService.confirmUpload(sellerId, productId, s3Key);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }
}
