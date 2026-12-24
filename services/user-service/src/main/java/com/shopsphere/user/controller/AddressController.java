package com.shopsphere.user.controller;

import com.shopsphere.user.dto.request.AddressRequest;
import com.shopsphere.user.dto.response.AddressResponse;
import com.shopsphere.user.security.UserPrincipal;
import com.shopsphere.user.service.AddressService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Endpoints under /api/addresses for the current user's own addresses. */
@Tag(name = "Addresses", description = "The logged-in user's own addresses")
@RestController
@RequestMapping("/api/addresses")
@RequiredArgsConstructor
public class AddressController {

    private final AddressService addressService;

    @Operation(summary = "List my addresses", description = "The default address comes first.")
    @GetMapping
    public List<AddressResponse> getAddresses(@AuthenticationPrincipal UserPrincipal principal) {
        return addressService.getAddresses(principal.getId());
    }

    @Operation(summary = "Get one of my addresses")
    @GetMapping("/{addressId}")
    public AddressResponse getAddress(@AuthenticationPrincipal UserPrincipal principal,
                                      @PathVariable UUID addressId) {
        return addressService.getAddress(principal.getId(), addressId);
    }

    @Operation(summary = "Add an address", description = "The first address always becomes the default.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AddressResponse createAddress(@AuthenticationPrincipal UserPrincipal principal,
                                         @Valid @RequestBody AddressRequest request) {
        return addressService.createAddress(principal.getId(), request);
    }

    @Operation(summary = "Update an address")
    @PutMapping("/{addressId}")
    public AddressResponse updateAddress(@AuthenticationPrincipal UserPrincipal principal,
                                         @PathVariable UUID addressId,
                                         @Valid @RequestBody AddressRequest request) {
        return addressService.updateAddress(principal.getId(), addressId, request);
    }

    @Operation(summary = "Make an address the default")
    @PatchMapping("/{addressId}/default")
    public AddressResponse setDefaultAddress(@AuthenticationPrincipal UserPrincipal principal,
                                             @PathVariable UUID addressId) {
        return addressService.setDefaultAddress(principal.getId(), addressId);
    }

    @Operation(summary = "Delete an address", description = "If it was the default, another address becomes the default.")
    @DeleteMapping("/{addressId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAddress(@AuthenticationPrincipal UserPrincipal principal,
                              @PathVariable UUID addressId) {
        addressService.deleteAddress(principal.getId(), addressId);
    }
}
