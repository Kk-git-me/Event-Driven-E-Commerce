package com.ecommerce.product.web;

import com.ecommerce.product.domain.CategoryEntity;
import com.ecommerce.product.repository.CategoryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/products/categories")
public class CategoryController {

    private final CategoryRepository categoryRepository;

    public CategoryController(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @GetMapping
    public ResponseEntity<List<CategoryEntity>> listCategories() {
        return ResponseEntity.ok(categoryRepository.findAll());
    }

    @PostMapping
    public ResponseEntity<CategoryEntity> createCategory(@RequestBody Map<String, String> body) {
        String name = body.get("name");
        String slug = body.getOrDefault("slug", name.toLowerCase().replaceAll("\\s+", "-"));
        String description = body.get("description");

        CategoryEntity entity = new CategoryEntity(UUID.randomUUID(), name, slug, description);
        return ResponseEntity.status(HttpStatus.CREATED).body(categoryRepository.save(entity));
    }
}
