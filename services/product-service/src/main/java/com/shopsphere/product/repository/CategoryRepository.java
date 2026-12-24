package com.shopsphere.product.repository;

import com.shopsphere.product.entity.Category;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

/** Data access for categories. */
public interface CategoryRepository extends MongoRepository<Category, String> {

    Optional<Category> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsByParentId(String parentId);

    List<Category> findByActiveTrue();
}
