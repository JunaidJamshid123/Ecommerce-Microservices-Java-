package com.shopsphere.product.entity;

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
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Objects;

/** Category document; parentId links categories into a tree. */
@Document(collection = "categories")
@Getter
@Setter
@NoArgsConstructor
public class Category {

    @Id
    @Setter(AccessLevel.NONE)
    private String id;

    private String name;
    @Indexed(unique = true)
    private String slug;

    private String description;
    @Indexed
    private String parentId;
    private boolean active = true;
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
        if (!(o instanceof Category other)) {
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
        return "Category{id='" + id + "', slug='" + slug + "', parentId='" + parentId + "', active=" + active + "}";
    }
}
