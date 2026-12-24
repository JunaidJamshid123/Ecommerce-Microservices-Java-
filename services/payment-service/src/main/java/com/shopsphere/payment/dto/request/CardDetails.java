package com.shopsphere.payment.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Test card details. Never stored or logged: toString() hides the number and CVC. */
public record CardDetails(
        @NotNull @Pattern(regexp = "\\d{12,19}", message = "must be 12 to 19 digits") String number,
        @NotNull @Min(1) @Max(12) Integer expiryMonth,
        @NotNull @Min(2000) @Max(2100) Integer expiryYear,
        @NotNull @Pattern(regexp = "\\d{3,4}", message = "must be 3 or 4 digits") String cvc
) {

    public String last4() {
        return number.substring(number.length() - 4);
    }

    @Override
    public String toString() {
        return "CardDetails{number=****" + (number == null || number.length() < 4 ? "" : last4()) + "}";
    }
}
