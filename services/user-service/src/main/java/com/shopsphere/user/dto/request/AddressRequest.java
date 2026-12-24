package com.shopsphere.user.dto.request;

import com.shopsphere.user.enums.AddressType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body for creating or updating an address. */
public record AddressRequest(

        @NotBlank @Size(max = 255)
        String addressLine,

        @NotBlank @Size(max = 100)
        String city,

        @Size(max = 100)
        String state,

        @NotBlank @Size(max = 100)
        String country,

        @Size(max = 20)
        String postalCode,

        @NotNull
        AddressType addressType,

        Boolean defaultAddress
) {
}
