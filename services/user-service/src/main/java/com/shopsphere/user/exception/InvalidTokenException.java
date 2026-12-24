package com.shopsphere.user.exception;

/** Thrown when a JWT is missing, invalid, expired or of the wrong type; mapped to 401. */
public class InvalidTokenException extends RuntimeException {

    public InvalidTokenException(String message) {
        super(message);
    }
}
