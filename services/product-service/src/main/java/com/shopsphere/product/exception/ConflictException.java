package com.shopsphere.product.exception;

/** Thrown when a request conflicts with existing data; mapped to 409. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
