package com.shopsphere.order.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/** The address fields order-service reads from user-service. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AddressSnapshot(UUID id, String addressLine, String city, String state, String country, String postalCode) {
}
