package com.shopsphere.product.repository;

import com.shopsphere.product.dto.request.ProductSearchCriteria;
import com.shopsphere.product.entity.Product;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.support.PageableExecutionUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Builds the MongoDB query for product search from the given criteria. */
@RequiredArgsConstructor
public class ProductRepositoryCustomImpl implements ProductRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public Page<Product> search(ProductSearchCriteria criteria, Pageable pageable) {
        Query query = new Query();
        List<Criteria> filters = buildFilters(criteria);
        if (!filters.isEmpty()) {
            query.addCriteria(new Criteria().andOperator(filters));
        }

        Query countQuery = Query.of(query);
        query.with(pageable);
        List<Product> content = mongoTemplate.find(query, Product.class);
        return PageableExecutionUtils.getPage(content, pageable,
                () -> mongoTemplate.count(countQuery, Product.class));
    }

    private static List<Criteria> buildFilters(ProductSearchCriteria criteria) {
        List<Criteria> filters = new ArrayList<>();

        if (criteria.status() != null) {
            filters.add(Criteria.where("status").is(criteria.status()));
        }
        if (criteria.categoryIds() != null) {
            filters.add(Criteria.where("categoryId").in(criteria.categoryIds()));
        }
        if (hasText(criteria.brand())) {
            filters.add(Criteria.where("brand").regex(exact(criteria.brand())));
        }
        if (criteria.minPrice() != null || criteria.maxPrice() != null) {
            Criteria price = Criteria.where("price");
            if (criteria.minPrice() != null) {
                price = price.gte(criteria.minPrice());
            }
            if (criteria.maxPrice() != null) {
                price = price.lte(criteria.maxPrice());
            }
            filters.add(price);
        }
        if (hasText(criteria.tag())) {
            filters.add(Criteria.where("tags").is(criteria.tag().trim().toLowerCase(Locale.ROOT)));
        }
        if (hasText(criteria.query())) {
            Pattern contains = Pattern.compile(Pattern.quote(criteria.query().trim()), Pattern.CASE_INSENSITIVE);
            filters.add(new Criteria().orOperator(
                    Criteria.where("name").regex(contains),
                    Criteria.where("brand").regex(contains),
                    Criteria.where("description").regex(contains),
                    Criteria.where("tags").regex(contains)));
        }
        return filters;
    }

    private static Pattern exact(String value) {
        return Pattern.compile("^" + Pattern.quote(value.trim()) + "$", Pattern.CASE_INSENSITIVE);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
