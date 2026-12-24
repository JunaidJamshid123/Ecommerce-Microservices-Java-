package com.shopsphere.product.entity;

import com.shopsphere.product.enums.ProductStatus;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Product document with price, images, attributes, tags and status; @Version prevents lost updates. */
@Document(collection = "products")
@CompoundIndexes({
        @CompoundIndex(name = "status_category_idx", def = "{'status': 1, 'categoryId': 1}"),
        @CompoundIndex(name = "status_price_idx", def = "{'status': 1, 'price': 1}"),
        @CompoundIndex(name = "status_created_idx", def = "{'status': 1, 'createdAt': -1}")
})
@Getter
@Setter
@NoArgsConstructor
public class Product {

    @Id
    @Setter(AccessLevel.NONE)
    private String id;
    @Indexed(unique = true)
    private String sku;

    private String name;
    @Indexed(unique = true)
    private String slug;

    private String description;

    private String brand;

    @Indexed
    private String categoryId;
    @Field(targetType = FieldType.DECIMAL128)
    private BigDecimal price;
    private String currency;
    private List<String> images = new ArrayList<>();

    private Map<String, String> attributes = new LinkedHashMap<>();
    @Indexed
    private List<String> tags = new ArrayList<>();

    private ProductStatus status = ProductStatus.DRAFT;
    @Version
    @Setter(AccessLevel.NONE)
    private Long version;

    @CreatedDate
    @Setter(AccessLevel.NONE)
    private Instant createdAt;

    @LastModifiedDate
    @Setter(AccessLevel.NONE)
    private Instant updatedAt;
    @CreatedBy
    @Setter(AccessLevel.NONE)
    private String createdBy;

    @LastModifiedBy
    @Setter(AccessLevel.NONE)
    private String updatedBy;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Product other)) {
            return false;
        }
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return "Product{id='" + id + "', sku='" + sku + "', slug='" + slug + "', status=" + status + "}";
    }
}
