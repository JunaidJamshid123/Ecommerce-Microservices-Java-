package com.shopsphere.product.enums;

import org.springframework.data.domain.Sort;

/** Sort orders supported by product search. */
public enum ProductSort {

    NEWEST(Sort.by(Sort.Direction.DESC, "createdAt")),
    PRICE_ASC(Sort.by(Sort.Direction.ASC, "price")),
    PRICE_DESC(Sort.by(Sort.Direction.DESC, "price")),
    NAME_ASC(Sort.by(Sort.Direction.ASC, "name"));

    private final Sort sort;

    ProductSort(Sort sort) {
        this.sort = sort;
    }

    public Sort toSort() {
        return sort.and(Sort.by(Sort.Direction.ASC, "id"));
    }
}
