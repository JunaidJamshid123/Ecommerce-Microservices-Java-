# Security

ShopSphere uses **stateless JWT authentication**. user-service is the only place where user tokens are **issued**. The API Gateway **validates** them for every routed request except the public ones, and user-service, product-service, inventory-service, order-service, payment-service and notification-service **validate them again** for their own endpoints. For calls between services, order-service and payment-service mint their own short-lived **service tokens** with a separate key ([Service-to-service tokens](#service-to-service-tokens)).

## 1. Overview

```mermaid
flowchart LR
    C[Client] -->|"1. POST /api/auth/login<br/>(public)"| G[API Gateway]
    G -->|forward| U[user-service]
    U -->|"2. access + refresh token"| C
    C -->|"3. Bearer access token"| G
    G -->|"4. validate JWT, check admin path,<br/>add X-User-* headers"| S[any service]
    S -->|"5. user-service re-validates<br/>and reloads the user"| DB[(users DB)]
```

| Layer | Component | Responsibility |
|---|---|---|
| Edge | `gateway.security.JwtAuthenticationFilter` (Spring Cloud Gateway `GlobalFilter`) | Rejects unauthenticated requests (401); enforces ADMIN/MANAGER on `/api/admin/**` (403); forwards identity headers |
| Edge | `gateway.security.JwtValidator` | Verifies signature, expiry, issuer and token type |
| Service | `user.security.SecurityConfig` | Spring Security filter chain: stateless, URL rules, JSON 401/403 responses, method security |
| Service | `user.security.JwtAuthenticationFilter` (`OncePerRequestFilter`) | Validates the token and reloads the user from the database for each request |
| Service | `user.security.JwtService` | Creates and parses access and refresh tokens |
| Service | `user.service.UserDetailsServiceImpl` | Loads users by email (login) or id (token) |
| Service | `@PreAuthorize` on `AdminUserController` | Fine-grained role checks |
| Service | `product.security.SecurityConfig` + `JwtAuthenticationFilter` + `JwtValidator` | Public catalog reads; JWT-validated catalog management; ADMIN-only deletes via `@PreAuthorize` |
| Service | `inventory.security.SecurityConfig` + `JwtAuthenticationFilter` + `JwtValidator` | Public availability reads; admin stock management; `/internal` reservation API for **service tokens only** (`validateServiceToken`, separate key); relays the caller's token to product-service |
| Service | `order.security.SecurityConfig` + `JwtAuthenticationFilter` + `JwtValidator` | Own cart and orders for any signed-in user; ADMIN/MANAGER on `/api/admin/orders`; `/internal/orders` for **service tokens only** (`validateServiceToken`); relays the customer's token to user-service |
| Service | `order.client.ServiceTokenProvider` | Signs the service tokens order-service sends to inventory-service's `/internal` API |
| Service | `payment.security.SecurityConfig` + `JwtAuthenticationFilter` + `JwtValidator` | Own payments for any signed-in user; ADMIN/MANAGER on `/api/admin/payments` (refunds) |
| Service | `payment.client.ServiceTokenProvider` | Signs the service tokens payment-service sends to order-service's `/internal` API |
| Service | `notification.security.SecurityConfig` + `JwtAuthenticationFilter` + `JwtValidator` | Own notifications for any signed-in user; ADMIN/MANAGER on `/api/admin/notifications` |

## 2. Credentials and passwords

- **Hashing:** passwords are hashed with **BCrypt** (`BCryptPasswordEncoder`, default strength 10). The plain password is never stored or logged.
- **Hiding passwords in logs:** `toString()` of `User`, `RegisterRequest`, `LoginRequest`, `ChangePasswordRequest`, `RefreshTokenRequest` and `AuthResponse` leaves out passwords and tokens.
- **Password policy (Bean Validation):**
  - 8–72 characters. BCrypt only uses the first 72 bytes, so longer passwords add nothing.
  - At least one letter and one digit.
- **Emails:** trimmed and **lower-cased** before they're stored or looked up, so `Ann@Example.com` and `ann@example.com` are the same account.
- **Login:** goes through Spring Security's `AuthenticationManager` → `DaoAuthenticationProvider` → `UserDetailsServiceImpl.loadUserByUsername`.
  - An unknown email and a wrong password both return **401 "Invalid email or password."**, so attackers can't learn which emails have accounts.
  - A disabled account returns **403 "This account is disabled."**
- **Changing a password** requires the current password, and the new one must differ from it.

## 3. Tokens

### 3.1 Format

Both tokens are compact JWS (signed JWTs) created with **jjwt 0.13.0** and signed with an **HMAC-SHA** key derived from `JWT_SECRET`.

| Claim | Access token | Refresh token | Meaning |
|---|:---:|:---:|---|
| `jti` | yes | yes | Random UUID per token |
| `iss` | yes | yes | Issuer, `shopsphere` (checked by both the gateway and user-service) |
| `sub` | yes | yes | User id (UUID). Not the email, because emails may change |
| `type` | `ACCESS` | `REFRESH` | Stops one kind of token being used as the other |
| `email` | yes | no | Caller's email |
| `roles` | yes | no | e.g. `["ROLE_CUSTOMER"]` |
| `iat`, `exp` | yes | yes | Issued-at and expiry |

| Setting | Value | Property |
|---|---|---|
| Access token lifetime | 15 minutes | `security.jwt.access-token-expiration` |
| Refresh token lifetime | 7 days | `security.jwt.refresh-token-expiration` |
| Issuer | `shopsphere` | `security.jwt.issuer` |

**Algorithm.** jjwt picks the HMAC strength from the key length: 32–47 bytes gives HS256, 48–63 bytes HS384, and 64 bytes or more HS512. The recommended `openssl rand -base64 48` produces a 48-byte key, so tokens use **HS384**.

### 3.2 Lifecycle

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant G as Gateway
    participant U as user-service
    C->>G: POST /api/auth/register or /login
    G->>U: forwarded (public path)
    U-->>C: { accessToken (15m), refreshToken (7d), user }
    loop each API call while the access token is valid
        C->>G: Authorization: Bearer accessToken
        G->>U: validated, forwarded
    end
    C->>G: POST /api/auth/refresh { refreshToken }
    G->>U: forwarded (public path)
    U->>U: verify refresh token, reload user, check enabled
    U-->>C: new accessToken + new refreshToken
```

- **Access token:** sent on every API call as `Authorization: Bearer <token>`.
- **Refresh token:** accepted **only** at `POST /api/auth/refresh`. It's rejected as an access token by both the gateway and user-service.
- **Refreshing:** reloads the user, so a deleted or disabled user can't get new tokens. Every refresh returns a new refresh token as well.

### 3.3 The signing secret

- **Source:** `JWT_SECRET` holds the key, Base64-encoded. It's bound to `security.jwt.secret` in user-service, product-service, inventory-service, order-service, payment-service, notification-service and the gateway, and all seven **must have the same value**.
- **Startup checks:** all seven refuse to start (fail fast) if the secret is:
  - missing,
  - not valid Base64, or
  - shorter than 256 bits (32 bytes) after decoding.
- **Whitespace:** spaces and line breaks in the value are ignored, so CRLF line endings or wrapped `openssl` output don't break it.
- **Never in the repository:** the secret isn't in any YAML file or in `config-repo/`. Locally it comes from the environment; in Docker it comes from `docker/.env`, which is git-ignored. Test classes use a test-only key.

## 4. API Gateway enforcement

File: `infrastructure/api-gateway/src/main/java/com/shopsphere/gateway/security/JwtAuthenticationFilter.java`

The filter is a `GlobalFilter` with order `HIGHEST_PRECEDENCE + 100`, so it runs before routing and load balancing. Global filters only run for requests that match a route, so the gateway's own `/actuator/health` isn't affected.

For each routed request:

1. **Strip identity headers.** Removes any incoming `X-User-Id`, `X-User-Email` and `X-User-Roles` headers, so clients can't forge them through the gateway.
2. **Reject dot segments.** A path with a `.` or `..` segment, including percent-encoded ones like `%2e%2e`, gets **400**. Otherwise `/api/products/../admin/users` would look like a public catalog path to the gateway, but the downstream service would normalize it to an admin path.
3. **Let public paths through.** These need no token:
   - `/api/auth/register`, `/api/auth/login` and `/api/auth/refresh` (exact match; a trailing slash is ignored);
   - **GET/HEAD** requests to `/api/products`, `/api/categories`, `/api/inventory` and anything below them (read-only catalog browsing and stock availability). Lookalikes such as `/api/productsX` are not public, and neither are writes to these paths.
   - `/internal/**` (inventory reservations for order-service, order confirmation and refunds for payment-service) has **no gateway route at all**, so the gateway answers 404. Even if it had one, the gateway would reject a service token, because it only accepts `type: ACCESS`.
4. **Require a bearer token.** A missing header, or one that doesn't start with `Bearer `, gets **401**.
5. **Validate the token** with `JwtValidator`:
   - the signature matches the shared key,
   - it hasn't expired,
   - `iss` is `shopsphere`,
   - `type` is `ACCESS`,
   - `sub` is present.

   If any check fails, the request gets **401 "Invalid or expired access token."**
6. **Check admin paths.** `/api/admin` and `/api/admin/**` (matched case-insensitively) need `ROLE_ADMIN` or `ROLE_MANAGER` in the `roles` claim. Otherwise the request gets **403**. This covers `/api/admin/users`, `/api/admin/products`, `/api/admin/categories`, `/api/admin/inventory`, `/api/admin/orders`, `/api/admin/payments` and `/api/admin/notifications`. `/api/cart`, `/api/orders`, `/api/payments` and `/api/notifications` are not public, so they need a valid token (step 4).
7. **Forward with identity headers.**
   - The gateway adds `X-User-Id` (from `sub`), `X-User-Email` and `X-User-Roles` (comma-separated).
   - The `Authorization` header is also forwarded, so services can validate the token themselves.

Rejections are `application/problem+json` and match the user-service format. A 401 also includes `WWW-Authenticate: Bearer`.

```json
{"type":"about:blank","title":"Unauthorized","status":401,"detail":"Authentication is required to access this resource.","instance":"/api/users/me"}
```

**Statelessness.** The gateway never contacts a database. It can't know whether a user was disabled after their token was issued; user-service handles that, as described next.

### 4.1 Rate limiting

Every gateway route has Spring Cloud Gateway's `RequestRateLimiter` filter with `RedisRateLimiter` (a token bucket stored in Redis, so all gateway instances share the same counts). Configuration: `rate-limit:` and the route `filters:` in the gateway's `application.yml`; key resolvers in `com.shopsphere.gateway.ratelimit.RateLimitConfig`.

| Traffic | Counted per | Default limit |
|---|---|---|
| `/api/auth/**` (login, register, refresh) | client IP | burst of 5, then 1 request every 12 s (**5 per minute**) |
| Every other route | user id (`X-User-Id`) when logged in, otherwise client IP | 20 requests/second, bursts up to 40 |

- **Per route:** each route keeps separate buckets (Redis key `request_rate_limiter.{<routeId>.<key>}`), so heavy catalog browsing doesn't use up a user's budget for orders.
- **Order:** `JwtAuthenticationFilter` runs first. Requests without a valid token are rejected with 401 before they're counted, and `X-User-Id` can be trusted because the filter removes any client-supplied copy.
- **Over the limit:** **429 Too Many Requests** with an empty body. Every limited response carries `X-RateLimit-Remaining`, `X-RateLimit-Burst-Capacity`, `X-RateLimit-Replenish-Rate` and `X-RateLimit-Requested-Tokens`.
- **Client IP:** the TCP peer address. `X-Forwarded-For` is ignored unless `rate-limit.trusted-proxies` is set to the number of proxies in front of the gateway, because clients could otherwise fake it.
- **If Redis is down:** requests are **allowed** (fail-open) and an error is logged, so a Redis outage doesn't take the API down. Redis is also left out of the gateway's health check for the same reason.
- **Tuning:** override any value with environment variables, e.g. `RATE_LIMIT_STANDARD_BURST_CAPACITY=100` or `RATE_LIMIT_AUTH_REQUESTED_TOKENS=6`.

## 5. user-service enforcement (Spring Security)

File: `services/user-service/src/main/java/com/shopsphere/user/security/SecurityConfig.java`

### 5.1 Filter chain

| Setting | Value | Why |
|---|---|---|
| CSRF | disabled | Bearer tokens in headers, no cookies, so no CSRF exposure |
| HTTP Basic, form login, logout | disabled | Token-only API |
| Session policy | `STATELESS` | No `HttpSession`; every request authenticates itself |
| JWT filter | `JwtAuthenticationFilter` added before `UsernamePasswordAuthenticationFilter` | Turns a bearer token into an authenticated `SecurityContext` |
| Method security | `@EnableMethodSecurity` | Turns on `@PreAuthorize` |
| 401 handler | JSON `ProblemDetail` | Consistent errors |
| 403 handler | JSON `ProblemDetail` | Consistent errors |

`JwtAuthenticationFilter` is deliberately **not** a Spring bean. If it were, Spring Boot would also register it as a plain servlet filter, and it would run twice.

### 5.2 URL rules

| Rule | Access |
|---|---|
| `POST /api/auth/register`, `/api/auth/login`, `/api/auth/refresh` | public |
| `/actuator/health`, `/actuator/health/**`, `/error` | public |
| `/api/admin/**` | `ROLE_ADMIN` or `ROLE_MANAGER` |
| everything else | authenticated |

### 5.3 Per-request token handling

`JwtAuthenticationFilter` (user-service) handles each request like this:

1. Reads `Authorization: Bearer <token>`.
2. Parses it as an **access** token with `JwtService.parseAccessToken`. This checks the signature, expiry, issuer and type.
3. Loads the user **from the database** by the token's `sub` (`UserDetailsServiceImpl.loadUserById`, roles fetched with an entity graph).
4. If the user exists **and is enabled**, it stores an authenticated `UserPrincipal` (id, email, authorities) in the `SecurityContext`.
5. If anything fails (bad token, unknown user, disabled user), the request continues **unauthenticated**. Protected endpoints then return 401.

The database lookup in step 3 is what makes **disabling or deleting a user take effect immediately**, even for tokens that haven't expired yet.

### 5.4 Roles and authorization

| Role | Assigned | Can do |
|---|---|---|
| `ROLE_CUSTOMER` | automatically on registration | own profile, password, addresses |
| `ROLE_MANAGER` | by an admin | everything a customer can, plus **read** user administration (`GET /api/admin/users`, `GET /api/admin/users/{id}`) |
| `ROLE_ADMIN` | first admin from `ADMIN_EMAIL`/`ADMIN_PASSWORD`; others by an admin | everything, including enable/disable, change roles and delete users |

- **Defining the rules:** `AdminUserController` is annotated `@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")`. Its write methods add `@PreAuthorize("hasRole('ADMIN')")`.
- **Self-protection:** admins can't disable, re-role or delete **their own** account (400), so they can't lock themselves out by accident.
- **Ownership:** every address query includes the caller's user id (`findByIdAndUserId`). Asking for someone else's address returns **404**, which doesn't reveal that it exists.
- **Role storage:** roles are rows in the `roles` table. The three built-in roles are seeded at startup by `DataInitializer`.

### 5.5 Error responses (`GlobalExceptionHandler`)

| Situation | Status |
|---|---|
| Validation failure (`@Valid`) | 400, with an `errors` field→message map |
| Malformed JSON, invalid enum, invalid UUID, out-of-range paging | 400 |
| Business rule broken (wrong current password, self-modification, unknown role) | 400 |
| Missing or invalid token on a protected endpoint | 401 |
| Wrong email or password | 401 |
| Invalid or expired refresh token | 401 |
| Disabled account at login | 403 |
| Insufficient role (URL rule or `@PreAuthorize`) | 403 |
| Resource not found or not owned | 404 |
| Email already registered, or a unique-constraint race | 409 |
| Anything unexpected | 500 with a generic message; the details are logged, not returned |

## 5b. product-service enforcement

Files: `services/product-service/src/main/java/com/shopsphere/product/security/`

The filter chain is configured the same way as user-service's: CSRF, HTTP Basic, form login and logout are disabled; sessions are stateless; and 401/403 responses are JSON `ProblemDetail`. The URL rules:

| Rule | Access |
|---|---|
| `GET /api/products`, `/api/products/**`, `/api/categories`, `/api/categories/**` | public (only ACTIVE products and active categories are ever returned) |
| `/actuator/health`, `/actuator/health/**`, `/error` | public |
| `/api/admin/**` | `ROLE_ADMIN` or `ROLE_MANAGER` (also `@PreAuthorize` on both admin controllers) |
| `DELETE /api/admin/products/{id}`, `DELETE /api/admin/categories/{id}` | `ROLE_ADMIN` only (`@PreAuthorize("hasRole('ADMIN')")`) |
| everything else | authenticated |

**Identity comes from the token.** product-service has no user table. Its `JwtAuthenticationFilter` validates the token (signature, expiry, issuer, `type=ACCESS`, subject) and builds an `AuthenticatedUser(id, email, roles)` principal directly from the claims. That has two consequences:
- **Auditing:** `createdBy`/`updatedBy` on products and categories record the JWT subject, i.e. the user id.
- **Revocation delay:** a user who is disabled or demoted in user-service keeps their catalog permissions **until the access token expires** (at most 15 minutes). See the limitations below.

A `UserDetailsService` that rejects every username is declared on purpose. It stops Spring Boot from creating its default in-memory user with a generated password.

**Input safety.** Search text is quoted before it reaches MongoDB (`Pattern.quote`), so input like `.*` or `(` is matched literally. Regex injection and catastrophic-backtracking (ReDoS) patterns aren't possible. Attribute keys may not contain `.` or `$`, which have special meaning in MongoDB field names.

## 5c. inventory-service enforcement

Files: `services/inventory-service/src/main/java/com/shopsphere/inventory/security/`. The filter chain is set up the same way as product-service's: identity comes from token claims and there's no user table.

| Rule | Access |
|---|---|
| `GET /api/inventory`, `/api/inventory/**` | public (availability only: product id, available quantity, in-stock flag) |
| `/actuator/health`, `/actuator/health/**`, `/error` | public |
| `/api/admin/**` (stock management, reservation admin) | `ROLE_ADMIN` or `ROLE_MANAGER` |
| `DELETE /api/admin/inventory/{productId}` | `ROLE_ADMIN` only (`@PreAuthorize`) |
| `/internal/**` (reserve, confirm, release) | **service token only** (`hasRole("SERVICE")`); user tokens, even an admin's, get 401; **not reachable through the gateway** |
| everything else | authenticated |

**Token relay to product-service.** When an admin creates an inventory record, `ProductClient` forwards the admin's own `Authorization` header to product-service's admin endpoint. product-service then enforces its own rules on that same user; inventory-service has no special privileges. If product-service rejects the token (401/403), the request fails with 403.

**Two kinds of token.** `JwtAuthenticationFilter` picks the validator by path: for paths starting with `/internal/` it calls `JwtValidator.validateServiceToken` (key from `SERVICE_JWT_SECRET`), for every other path the normal access-token check (key from `JWT_SECRET`). So a user token on `/internal/**` gets 401, and a service token on the normal APIs gets 401 as well. See [Service-to-service tokens](#service-to-service-tokens).

**Audit.** Every stock movement records `performedBy`: the JWT subject (a user id, or `order-service` for reservations), or `system` for the expiry job. Each reservation records `reservedBy`.

## 5d. order-service enforcement

Files: `services/order-service/src/main/java/com/shopsphere/order/security/`. Same pattern as product-service and inventory-service: stateless, identity from the access-token claims (`type=ACCESS`, signed with `JWT_SECRET`), no user table, JSON 401/403. Like inventory-service, `JwtAuthenticationFilter` validates service tokens instead (key from `SERVICE_JWT_SECRET`) for paths starting with `/internal/`.

| Rule | Access |
|---|---|
| `/actuator/health`, `/actuator/health/**`, `/error`, API docs | public |
| `/api/admin/**` (order administration) | `ROLE_ADMIN` or `ROLE_MANAGER` |
| `/internal/**` (read an order, payment succeeded, refund) | **service token only** (`hasRole("SERVICE")`); user tokens, even an admin's, get 401; **not reachable through the gateway** |
| everything else (`/api/cart/**`, `/api/orders/**`) | authenticated |

- **Ownership:** cart and order queries are scoped to the caller's user id. Another user's order gives **404**, which doesn't reveal that it exists. Only the order's owner (or an admin through `/api/admin/orders`) can cancel it.
- **Token relay to user-service:** at checkout, `UserClient` forwards the customer's own `Authorization` header to `GET /api/addresses/{id}`, so user-service's ownership rule decides whether the address can be used. order-service can't read anyone else's address.
- **No credentials for product-service:** product lookups use the public catalog, which only returns ACTIVE products.
- **Service token to inventory-service:** reservations are made with order-service's own service token, not the customer's token (next section).
- **Audit:** status changes made through `/internal/orders` record the token subject (`payment-service`) as `changedBy` in the order history.

## 5e. payment-service enforcement

Files: `services/payment-service/src/main/java/com/shopsphere/payment/security/`. Same pattern as order-service: stateless, identity from user access-token claims only (`type=ACCESS`, signed with `JWT_SECRET`), no user table, JSON 401/403. payment-service has no `/internal` API of its own.

| Rule | Access |
|---|---|
| `/actuator/health`, `/actuator/health/**`, `/error`, API docs | public |
| `/api/admin/**` (payment administration, refunds) | `ROLE_ADMIN` or `ROLE_MANAGER` |
| everything else (`/api/payments/**`) | authenticated |

- **Ownership:** payment queries are scoped to the caller's user id (404 otherwise), and a payment can only be made for an order the caller owns, which payment-service checks against order-service before charging.
- **The amount comes from order-service,** never from the request, so a client can't pay less than the order total.
- **No double charge:** the `Idempotency-Key` is unique per user, and a partial unique index allows only one PROCESSING, SUCCEEDED or REFUNDED payment per order, so retries and parallel requests can't charge twice.
- **No card data stored or logged:** only the brand and last four digits are kept. `CardDetails.toString()` hides the number and CVC.
- **Service token to order-service:** reading the order and confirming or refunding it use payment-service's own service token (subject `payment-service`), not the customer's token (next section).

## 5f. notification-service enforcement

Files: `services/notification-service/src/main/java/com/shopsphere/notification/security/`. Same pattern as payment-service: stateless, identity from user access-token claims only (`type=ACCESS`, signed with `JWT_SECRET`), no user table, JSON 401/403. It has no `/internal` API and calls no other service.

| Rule | Access |
|---|---|
| `/actuator/health`, `/actuator/health/**`, `/error`, API docs | public |
| `/api/admin/**` (all notifications) | `ROLE_ADMIN` or `ROLE_MANAGER` |
| everything else (`/api/notifications/**`) | authenticated |

- **Ownership:** a customer sees only notifications whose `user_id` equals the token's `sub`; another user's notification id gives 404.
- **Events are trusted input from the broker:** the RabbitMQ queues are not reachable through the gateway. The broker requires the `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` user, and Docker publishes its ports only on `127.0.0.1`. Anyone holding those credentials could publish fake events and trigger emails, so treat them like a service secret.
- **Email content:** templates are plain text and only contain order and payment fields (order number, amounts, card brand and last four digits); no card numbers or passwords ever reach an event.

## Service-to-service tokens

inventory-service's `/internal` reservation API and order-service's `/internal` order API must only be callable by other services, never by users. Services therefore authenticate with their own **service tokens**, signed with a second secret.

| Item | Value |
|---|---|
| Secret | `SERVICE_JWT_SECRET`, Base64, at least 256 bits, and a **different value from `JWT_SECRET`**. In `docker/.env` (template `docker/.env.example`); given only to order-service (signs for inventory, verifies from payment), inventory-service (verifies) and payment-service (signs) |
| Signers | `order.client.ServiceTokenProvider` (`sub=order-service`, for inventory-service) and `payment.client.ServiceTokenProvider` (`sub=payment-service`, for order-service): HMAC-signed JWTs with `iss=shopsphere`, `type=SERVICE`, `roles=["ROLE_SERVICE"]` |
| Lifetime | 5 minutes (`security.jwt.service-token-ttl`); the token is reused until 1 minute before it expires, then a new one is signed |
| Verifiers | `inventory.security.JwtValidator.validateServiceToken` and `order.security.JwtValidator.validateServiceToken`, with their own key: checks signature, expiry, issuer, `type=SERVICE` and the `ROLE_SERVICE` role |
| Where it's accepted | only paths starting with `/internal/` in inventory-service and order-service; their `SecurityConfig` requires `hasRole("SERVICE")` on `/internal/**` |

- **User tokens can't reach the internal API.** A user token, even an admin's, gets **401** on `/internal/**`. A service token gets **401** on every other inventory or order endpoint.
- **The gateway can't be used either.** It has no `/internal` route (404), and it only accepts `type: ACCESS` tokens.
- **Why a separate key:** holders of `JWT_SECRET` (the gateway and every service) can create user tokens, but not service tokens, and the other way round. A leaked user-token key doesn't open the internal API.
- **All three services refuse to start** if `SERVICE_JWT_SECRET` is missing, not Base64, or shorter than 256 bits.
- **Trying it by hand:** [inventory-service.md](../api-documentation/inventory-service.md#reservations-for-services-direct-to-port-8084-service-token) has a short script that mints a 5-minute service token from `docker/.env`.
- **Still to improve:** all three services share one symmetric key, so any of them could mint service tokens for the others (inventory-service could call order-service's internal API, for example). See the limitations below.

## 6. Defense in depth

| Threat | Mitigation |
|---|---|
| Calling services without logging in | Gateway 401; user-service also 401 if called directly |
| Forged or tampered token | HMAC signature check in both places |
| Expired token | `exp` checked in both places |
| Using a refresh token as an access token | `type` claim checked in both places |
| Token from another issuer or system | `iss` checked in both places |
| Customer calling admin endpoints | Gateway 403 on `/api/admin/**`; user-service URL rule and `@PreAuthorize` 403 |
| Disabled or deleted user with a still-valid token | user-service reloads the user on every request; refresh is refused |
| Forged `X-User-*` headers sent through the gateway | Stripped by the gateway before forwarding |
| Account enumeration at login | Same 401 message for unknown email and wrong password |
| Reading another user's data | Queries scoped to the caller's id; 404 otherwise |
| Leaking secrets | Secrets only in environment variables and the git-ignored `docker/.env`; passwords and tokens left out of `toString()`; generic 500 messages |
| Weak signing key | Startup fails if the key is under 256 bits |
| Path tricks to reach protected routes through public ones (`/api/products/../admin/...`) | Gateway rejects `.`/`..` segments (400); downstream services still require a token for admin paths |
| Regex injection in product search | Search input is quoted (`Pattern.quote`) |
| Customer or manager modifying or deleting the catalog | Gateway 403 for customers; product-service URL rules plus `@PreAuthorize` (deletes need ADMIN) |
| Lost updates from concurrent edits | `@Version` optimistic locking (409) |
| Overselling under concurrent orders | Row locks (`SELECT … FOR UPDATE`) in a fixed order, plus database CHECK constraints (`0 <= reserved <= onHand`) |
| Clients calling the reservation or internal order API | `/internal/**` isn't routed by the gateway; inventory-service and order-service accept only service tokens (`ROLE_SERVICE`, signed with `SERVICE_JWT_SECRET`), so user tokens, even an admin's, get 401 |
| Customer reading another customer's order | order queries scoped to the caller's id; 404 otherwise |
| Checkout with someone else's address | the customer's token is relayed to user-service, which only returns the caller's own addresses |
| Paying a stale price from the cart | checkout re-reads every product and uses the current price |
| Paying less than the order total | payment-service always takes the amount from order-service, never from the request |
| Charging an order twice (retries, double clicks, parallel requests) | `Idempotency-Key` unique per user, plus a partial unique index allowing one live payment per order |
| Leaking card data | only card brand and last four digits are stored; the number and CVC are hidden from `toString()` and never logged |
| Refunding goods that have already shipped | order-service refuses the refund (409) once the order is SHIPPED, and then no money is returned |
| A service gaining more rights than the caller | Token relay: product-service and user-service see the original user's token and roles; service credentials are limited to `/internal/**` on inventory-service and order-service |

## 7. Known limitations and next steps

| Limitation | Impact | Suggested fix |
|---|---|---|
| **No token revocation or logout.** Tokens are stateless. | A stolen access token works through the **gateway** for up to 15 minutes. A stolen refresh token can mint new tokens for up to 7 days, unless the user is disabled. | Store refresh tokens in the database (hashed, with rotation and reuse detection); add `POST /api/auth/logout`; optionally a token deny-list |
| **Password change doesn't end other sessions** | Old tokens stay valid until they expire | Store a token version or `passwordChangedAt` per user and reject tokens issued before it |
| **Shared symmetric secret** | Anything holding `JWT_SECRET` (the gateway, product-, inventory-, order-, payment- and notification-service) could also **create** user tokens; every new service that validates tokens widens this | Switch to RS256/ES256: user-service signs with a private key and publishes a JWKS endpoint; the gateway and services verify with the public key only |
| **Service ports published in Docker** | In development, services can be reached directly, bypassing the gateway. user-service still requires a valid token, but future services that trust `X-User-*` headers would be exposed | In production, publish only 8080; keep services on a private network; consider mTLS between services |
| **Login limit is per IP, not per account** | The gateway allows 5 login attempts per minute per IP, but an attacker with many IPs can still try passwords against one account; in Docker Desktop all local clients share one IP | Add a per-email attempt counter or temporary account lockout in user-service |
| **No email verification or password reset** | `email_verified` is stored but never set to true by a flow | Add verification and reset flows (via notification-service) |
| **No CORS policy** | Browser frontends on another origin will be blocked | Configure CORS at the gateway |
| **No HTTPS termination** | Traffic is plain HTTP locally | Terminate TLS at a load balancer or ingress in front of the gateway |
| **Service tokens use a shared symmetric key** | order-, inventory- and payment-service all hold `SERVICE_JWT_SECRET`, so any of them could mint service tokens; adding more internal callers spreads the key further. Service ports are still published in development, so anyone holding the key can call ports 8083 and 8084 directly | Asymmetric keys (each service signs with its own private key), OAuth2 client credentials from an authorization server, or mTLS between services; in production, don't publish service ports |
| **product-service trusts token claims until they expire** | A disabled or demoted admin or manager can still change the catalog for up to 15 minutes | Shorter access tokens, a revocation list, or a lookup against user-service for write operations |
| **Simulated payment provider** | `FakePaymentProvider` stands in for a real card processor; no real money moves and there are no provider webhooks to verify | Integrate a real provider (e.g. Stripe) with its hosted card fields or tokens so card numbers never reach ShopSphere, and verify webhook signatures |
| **One shared RabbitMQ user** | user-, order-, payment- and notification-service use the same broker credentials, so any of them (or anyone with `docker/.env`) could publish any event; the management UI uses the same user | A separate RabbitMQ user per service with publish/consume permissions limited to its own exchange or queue; TLS for AMQP outside a private network |
| **Copied JWT classes** | product-, inventory-, order-, payment- and notification-service each carry their own copy of `JwtValidator` and the filter | A shared security library |
