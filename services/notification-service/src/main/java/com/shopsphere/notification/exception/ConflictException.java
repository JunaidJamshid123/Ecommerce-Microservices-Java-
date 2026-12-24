package com.shopsphere.notification.exception;

/** Thrown when a request conflicts with the current state; mapped to 409. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
