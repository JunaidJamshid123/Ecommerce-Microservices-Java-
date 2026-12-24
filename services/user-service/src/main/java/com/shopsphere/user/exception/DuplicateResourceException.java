package com.shopsphere.user.exception;

/** Thrown when a unique value (such as an email) already exists; mapped to 409. */
public class DuplicateResourceException extends RuntimeException {

    public DuplicateResourceException(String message) {
        super(message);
    }
}
