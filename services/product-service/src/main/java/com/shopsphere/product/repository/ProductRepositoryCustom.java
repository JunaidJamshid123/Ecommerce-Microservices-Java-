package com.shopsphere.product.repository;

import com.shopsphere.product.dto.request.ProductSearchCriteria;
import com.shopsphere.product.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Custom product search with optional filters, sorting and paging. */
public interface ProductRepositoryCustom {

    Page<Product> search(ProductSearchCriteria criteria, Pageable pageable);
}
