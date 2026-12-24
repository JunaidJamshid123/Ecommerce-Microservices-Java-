package com.shopsphere.product.repository;

import com.shopsphere.product.entity.Product;
import com.shopsphere.product.enums.ProductStatus;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

/** Data access for products; search comes from ProductRepositoryCustom. */
public interface ProductRepository extends MongoRepository<Product, String>, ProductRepositoryCustom {

    Optional<Product> findByIdAndStatus(String id, ProductStatus status);

    Optional<Product> findBySlugAndStatus(String slug, ProductStatus status);

    boolean existsBySku(String sku);

    boolean existsBySlug(String slug);

    boolean existsByCategoryId(String categoryId);
}
