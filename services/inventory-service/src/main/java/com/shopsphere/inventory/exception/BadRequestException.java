package com.shopsphere.inventory.exception;

/** Thrown for invalid requests; mapped to 400. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
