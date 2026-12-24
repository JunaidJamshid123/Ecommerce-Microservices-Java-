package com.shopsphere.user.dto.response;

import com.shopsphere.user.enums.AddressType;

import java.util.UUID;

/** Address returned by the API. */
public record AddressResponse(
        UUID id,
        String addressLine,
        String city,
        String state,
        String country,
        String postalCode,
        AddressType addressType,
        boolean defaultAddress
) {
}
