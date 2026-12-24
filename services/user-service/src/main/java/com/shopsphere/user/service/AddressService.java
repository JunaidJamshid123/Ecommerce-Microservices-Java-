package com.shopsphere.user.service;

import com.shopsphere.user.dto.request.AddressRequest;
import com.shopsphere.user.dto.response.AddressResponse;
import com.shopsphere.user.entity.User;
import com.shopsphere.user.entity.UserAddress;
import com.shopsphere.user.exception.ResourceNotFoundException;
import com.shopsphere.user.mapper.AddressMapper;
import com.shopsphere.user.repository.AddressRepository;
import com.shopsphere.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Business logic for addresses, including keeping exactly one default address. */
@Service
@RequiredArgsConstructor
public class AddressService {

    private final AddressRepository addressRepository;
    private final UserRepository userRepository;
    private final AddressMapper addressMapper;

    @Transactional(readOnly = true)
    public List<AddressResponse> getAddresses(UUID userId) {
        return addressRepository.findByUserIdOrderByDefaultAddressDesc(userId).stream()
                .map(addressMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public AddressResponse getAddress(UUID userId, UUID addressId) {
        return addressMapper.toResponse(findAddress(userId, addressId));
    }

    @Transactional
    public AddressResponse createAddress(UUID userId, AddressRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> ResourceNotFoundException.of("User", userId));

        UserAddress address = addressMapper.toEntity(request);
        boolean makeDefault = user.getAddresses().isEmpty() || Boolean.TRUE.equals(request.defaultAddress());
        if (makeDefault) {
            clearDefault(user);
        }
        address.setDefaultAddress(makeDefault);
        user.addAddress(address);

        return addressMapper.toResponse(addressRepository.saveAndFlush(address));
    }

    @Transactional
    public AddressResponse updateAddress(UUID userId, UUID addressId, AddressRequest request) {
        UserAddress address = findAddress(userId, addressId);
        addressMapper.updateEntity(address, request);
        if (request.defaultAddress() != null) {
            if (request.defaultAddress()) {
                clearDefault(address.getUser());
            }
            address.setDefaultAddress(request.defaultAddress());
        }
        return addressMapper.toResponse(addressRepository.saveAndFlush(address));
    }

    @Transactional
    public AddressResponse setDefaultAddress(UUID userId, UUID addressId) {
        UserAddress address = findAddress(userId, addressId);
        clearDefault(address.getUser());
        address.setDefaultAddress(true);
        return addressMapper.toResponse(addressRepository.saveAndFlush(address));
    }

    @Transactional
    public void deleteAddress(UUID userId, UUID addressId) {
        UserAddress address = findAddress(userId, addressId);
        User user = address.getUser();
        boolean wasDefault = address.isDefaultAddress();

        user.removeAddress(address);

        if (wasDefault) {
            user.getAddresses().stream()
                    .min(Comparator.comparing(UserAddress::getId))
                    .ifPresent(next -> next.setDefaultAddress(true));
        }
    }

    private UserAddress findAddress(UUID userId, UUID addressId) {
        return addressRepository.findByIdAndUserId(addressId, userId)
                .orElseThrow(() -> ResourceNotFoundException.of("Address", addressId));
    }

    private static void clearDefault(User user) {
        user.getAddresses().forEach(existing -> existing.setDefaultAddress(false));
    }
}
