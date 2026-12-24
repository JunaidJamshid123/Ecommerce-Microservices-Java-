package com.shopsphere.notification.security;

import java.util.List;

/** The caller's id, email and roles, taken from a verified access token. */
public record AuthenticatedUser(String id, String email, List<String> roles) {
}
