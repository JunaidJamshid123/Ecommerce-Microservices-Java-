package com.shopsphere.user.dto.request;

/** Shared regex rules for request validation: password strength and phone number format. */
final class ValidationPatterns {

    static final String PASSWORD = "^(?=.*[A-Za-z])(?=.*\\d).+$";
    static final String PASSWORD_MESSAGE = "must contain at least one letter and one digit";

    static final String PHONE = "^\\+?[0-9 ()-]{7,20}$";
    static final String PHONE_MESSAGE = "must be a valid phone number";

    private ValidationPatterns() {
    }
}
