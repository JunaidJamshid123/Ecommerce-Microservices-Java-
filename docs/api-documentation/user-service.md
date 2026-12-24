# user-service API

Call these through the API Gateway at `http://localhost:8080`. Every endpoint except the three under `/api/auth` requires an access token:

```
Authorization: Bearer <accessToken>
```

Errors use the RFC 9457 problem format (`application/problem+json`):

```json
{"type":"about:blank","title":"Unauthorized","status":401,"detail":"Invalid or expired access token.","instance":"/api/users/me"}
```

A validation error (400) also includes an `errors` object that maps each field to its message.

## Authentication (`/api/auth`, public)

| Method | Path | Body | Success |
|---|---|---|---|
| POST | `/api/auth/register` | `{firstName, lastName, email, password, phoneNumber?}` | 201 + `AuthResponse` |
| POST | `/api/auth/login` | `{email, password}` | 200 + `AuthResponse` |
| POST | `/api/auth/refresh` | `{refreshToken}` | 200 + `AuthResponse` (new access and refresh token) |

`AuthResponse`:

```json
{
  "accessToken": "eyJ...",
  "refreshToken": "eyJ...",
  "tokenType": "Bearer",
  "expiresIn": 900,
  "user": { "id": "…", "firstName": "Ann", "lastName": "Lee", "email": "ann@example.com",
            "phoneNumber": null, "enabled": true, "emailVerified": false,
            "roles": ["ROLE_CUSTOMER"], "createdAt": "…", "updatedAt": "…" }
}
```

- **Password rules:** 8–72 characters, with at least one letter and one digit.
- **Emails:** emails ignore upper/lower case (they're stored in lowercase). An email that's already registered gets `409`.
- **Login errors:** a wrong email or password gets `401` with the same message either way. A disabled account gets `403`.
- **Token lifetimes:** access tokens last 15 minutes and refresh tokens last 7 days. A refresh token is rejected where an access token is expected, and the reverse.

### Domain events

Registration records a **`UserRegistered`** event (routing key `user.registered`, data `firstName`, `lastName`, plus the user's id and email) in the `outbox_events` table, in the same transaction as the new user (Hibernate creates the table, like the others in this service). The outbox publisher sends it to the RabbitMQ exchange `shopsphere.events` about a second later, and notification-service sends the welcome email ([notification-service.md](notification-service.md)). The admin created at startup from `ADMIN_EMAIL` gets no event.

## Current user (`/api/users/me`, any authenticated user)

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/api/users/me` | none | 200 + user |
| PUT | `/api/users/me` | `{firstName, lastName, phoneNumber?}` | 200 + user |
| PUT | `/api/users/me/password` | `{currentPassword, newPassword}` | 204 |

## Addresses (`/api/addresses`, any authenticated user, own addresses only)

| Method | Path | Body | Success |
|---|---|---|---|
| GET | `/api/addresses` | none | 200 + list (the default address first) |
| GET | `/api/addresses/{id}` | none | 200 + address |
| POST | `/api/addresses` | `AddressRequest` | 201 + address |
| PUT | `/api/addresses/{id}` | `AddressRequest` | 200 + address |
| PATCH | `/api/addresses/{id}/default` | none | 200 + address |
| DELETE | `/api/addresses/{id}` | none | 204 |

`AddressRequest`: `{addressLine, city, state?, country, postalCode?, addressType, defaultAddress?}`. `addressType` is one of `HOME`, `WORK`, `BILLING`, `SHIPPING` or `OTHER`.

How the default address works:
- A user has at most one default address.
- Their first address always becomes the default.
- Setting `defaultAddress: true` on another address removes the flag from the old one.
- Deleting the default address makes another address the default.
- Another user's address returns `404`.

## Administration (`/api/admin/users`)

| Method | Path | Body | Roles | Success |
|---|---|---|---|---|
| GET | `/api/admin/users?page=0&size=20` | none | ADMIN, MANAGER | 200 + page |
| GET | `/api/admin/users/{id}` | none | ADMIN, MANAGER | 200 + user |
| PATCH | `/api/admin/users/{id}/status` | `{enabled}` | ADMIN | 200 + user |
| PUT | `/api/admin/users/{id}/roles` | `{roles: ["ROLE_MANAGER", "customer"]}` | ADMIN | 200 + user |
| DELETE | `/api/admin/users/{id}` | none | ADMIN | 204 |

- **Page format:** `{content, page, size, totalElements, totalPages}`. `size` must be between 1 and 100.
- **Role names:** role names ignore case, and the `ROLE_` prefix is optional. An unknown role gets `400`.
- **Self-protection:** admins can't disable, re-role or delete their own account (`400`).
- **Disabling an account:** this blocks login, and the user's existing tokens stop working on their next request.
- **The first admin:** set `ADMIN_EMAIL` and `ADMIN_PASSWORD` before starting user-service. After that, admins can promote other users.
