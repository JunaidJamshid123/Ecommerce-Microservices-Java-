package com.shopsphere.product.dto.request;

import com.shopsphere.product.enums.ProductStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Request body for creating or replacing a product. */
public record ProductRequest(

        @NotBlank @Size(max = 64)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9-]*$", message = "may only contain letters, digits and dashes")
        String sku,

        @NotBlank @Size(max = 200)
        String name,

        @Size(max = 5000)
        String description,

        @Size(max = 100)
        String brand,

        @NotBlank
        String categoryId,

        @NotNull
        @DecimalMin(value = "0.01")
        @Digits(integer = 10, fraction = 2)
        BigDecimal price,

        @Pattern(regexp = "^[A-Z]{3}$", message = "must be a 3-letter ISO 4217 code, e.g. USD")
        String currency,

        @Size(max = 20)
        List<@NotBlank @Size(max = 2048)
            @Pattern(regexp = "^https?://\\S+$", message = "must be an http(s) URL") String> images,

        @Size(max = 50)
        Map<@NotBlank @Size(max = 50)
            @Pattern(regexp = "^[^.$]+$", message = "may not contain '.' or '$'") String,
            @NotNull @Size(max = 500) String> attributes,

        @Size(max = 30)
        List<@NotBlank @Size(max = 50) String> tags,

        ProductStatus status
) {
}
