package com.shopsphere.order.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Copy of the user's address taken at checkout, so later address edits don't change past orders. */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ShippingAddress {

    @Column(name = "ship_address_line", nullable = false)
    private String addressLine;

    @Column(name = "ship_city", nullable = false, length = 100)
    private String city;

    @Column(name = "ship_state", length = 100)
    private String state;

    @Column(name = "ship_country", nullable = false, length = 100)
    private String country;

    @Column(name = "ship_postal_code", length = 20)
    private String postalCode;
}
