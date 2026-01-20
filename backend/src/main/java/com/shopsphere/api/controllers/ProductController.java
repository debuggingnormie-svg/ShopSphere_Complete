package com.shopsphere.api.controllers;

import com.shopsphere.api.dto.requestDTO.ProductRequest;
import com.shopsphere.api.dto.responseDTO.ProductResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
@lombok.extern.slf4j.Slf4j
public class ProductController {

    private final com.shopsphere.api.services.ProductService productService;
    private final com.shopsphere.api.services.FileStorageService fileStorageService;
    private final com.shopsphere.api.services.InventoryService inventoryService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    @GetMapping
    public ResponseEntity<List<ProductResponse>> getAllProducts() {
        log.info("Fetching all products");
        List<ProductResponse> products = productService.getAllProducts();
        products.forEach(this::populateInventoryData);
        return ResponseEntity.ok(products);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ProductResponse> getProductById(@PathVariable String id) {
        log.debug("Fetching product details for ID: {}", id);
        return productService.getProductById(id)
                .map(product -> {
                    populateInventoryData(product);
                    return ResponseEntity.ok(product);
                })
                .orElseGet(() -> {
                    log.error("Product not found with ID: {}", id);
                    return ResponseEntity.notFound().build();
                });
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping(consumes = { "multipart/form-data" })
    public ResponseEntity<ProductResponse> createProductWithImage(
            @RequestPart("product") String productJson,
            @RequestPart(value = "image", required = false) org.springframework.web.multipart.MultipartFile image)
            throws java.io.IOException {
        log.info("Creating product with possible image upload");
        ProductRequest productRequest = objectMapper.readValue(productJson, ProductRequest.class);

        if (image != null && !image.isEmpty()) {
            String imagePath = fileStorageService.saveFile(image);
            productRequest.setPreviewImage(imagePath);
            log.info("Image uploaded and saved to: {}", imagePath);
        }

        ProductResponse savedProduct = productService.saveProduct(productRequest);

        // Handle Inventory
        inventoryService.initializeInventory(savedProduct.getProductId(),
                productRequest.getStockLevel(),
                productRequest.getReorderThreshold());

        populateInventoryData(savedProduct);
        log.info("Product created successfully with ID: {}", savedProduct.getProductId());
        return ResponseEntity.ok(savedProduct);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ResponseEntity<ProductResponse> saveProduct(@RequestBody ProductRequest productRequest) {
        log.info("Creating product without image upload");
        ProductResponse savedProduct = productService.saveProduct(productRequest);

        // Handle Inventory
        inventoryService.initializeInventory(savedProduct.getProductId(),
                productRequest.getStockLevel(),
                productRequest.getReorderThreshold());

        populateInventoryData(savedProduct);
        log.info("Product created successfully with ID: {}", savedProduct.getProductId());
        return ResponseEntity.ok(savedProduct);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteProduct(@PathVariable String id) {
        log.info("Deleting product ID: {}", id);
        productService.deleteProduct(id);
        inventoryService.deleteInventory(id);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{id}")
    public ResponseEntity<ProductResponse> updateProduct(@PathVariable String id,
            @RequestBody ProductRequest productRequest) {
        log.info("Updating product ID: {}", id);
        ProductResponse updatedProduct = productService.updateProduct(id, productRequest);

        // Handle Inventory Update if provided
        if (productRequest.getStockLevel() != null || productRequest.getReorderThreshold() != null) {
            com.shopsphere.api.dto.requestDTO.StockUpdateRequest stockUpdate = new com.shopsphere.api.dto.requestDTO.StockUpdateRequest();
            stockUpdate.setQuantity(productRequest.getStockLevel());
            stockUpdate.setThreshold(productRequest.getReorderThreshold());
            inventoryService.updateInventory(id, stockUpdate);
        }

        populateInventoryData(updatedProduct);
        return ResponseEntity.ok(updatedProduct);
    }

    private void populateInventoryData(ProductResponse product) {
        try {
            var inventory = inventoryService.getInventory(product.getProductId());
            if (inventory != null) {
                product.setStockLevel(inventory.getQuantity());
                product.setReorderThreshold(inventory.getReorderThreshold());
            }
        } catch (Exception e) {
            log.error("Failed to fetch inventory for product ID: {}", product.getProductId(), e);
            product.setStockLevel(0);
            product.setReorderThreshold(0);
        }
    }
}
