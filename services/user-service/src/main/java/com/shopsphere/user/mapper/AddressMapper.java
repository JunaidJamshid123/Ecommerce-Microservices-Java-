package com.shopsphere.user.mapper;

import com.shopsphere.user.dto.request.AddressRequest;
import com.shopsphere.user.dto.response.AddressResponse;
import com.shopsphere.user.entity.UserAddress;
import org.springframework.stereotype.Component;

/** Converts between address entities and DTOs. */
@Component
public class AddressMapper {

    public AddressResponse toResponse(UserAddress address) {
        return new AddressResponse(
                address.getId(),
                address.getAddressLine(),
                address.getCity(),
                address.getState(),
                address.getCountry(),
                address.getPostalCode(),
                address.getAddressType(),
                address.isDefaultAddress());
    }

    public UserAddress toEntity(AddressRequest request) {
        UserAddress address = new UserAddress();
        updateEntity(address, request);
        return address;
    }

    public void updateEntity(UserAddress address, AddressRequest request) {
        address.setAddressLine(request.addressLine().trim());
        address.setCity(request.city().trim());
        address.setState(trimToNull(request.state()));
        address.setCountry(request.country().trim());
        address.setPostalCode(trimToNull(request.postalCode()));
        address.setAddressType(request.addressType());
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
