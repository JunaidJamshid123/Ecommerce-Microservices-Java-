package com.shopsphere.inventory.exception;

/** Thrown when another service can't be reached; mapped to 503. */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
