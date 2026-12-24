# API documentation

| Service | Status | Reference |
|---|---|---|
| user-service | Implemented | [user-service.md](user-service.md) |
| product-service | Implemented | [product-service.md](product-service.md) |
| order-service | Implemented | [order-service.md](order-service.md) |
| inventory-service | Implemented | [inventory-service.md](inventory-service.md) |
| payment-service | Implemented | [payment-service.md](payment-service.md) |
| notification-service | Implemented | [notification-service.md](notification-service.md) |

## Interactive docs (Swagger UI)

Every implemented service publishes an OpenAPI 3 spec and a Swagger UI, generated from the code (springdoc-openapi).

| What | URL |
|---|---|
| **All services in one page** (pick a service in the top-right dropdown) | http://localhost:8080/swagger-ui.html |
| user-service only | http://localhost:8081/swagger-ui.html |
| product-service only | http://localhost:8082/swagger-ui.html |
| order-service only (try its `/internal` endpoints here, with a service token) | http://localhost:8083/swagger-ui.html |
| inventory-service only (try its `/internal` endpoints here, with a service token) | http://localhost:8084/swagger-ui.html |
| payment-service only | http://localhost:8085/swagger-ui.html |
| notification-service only | http://localhost:8086/swagger-ui.html |
| Raw OpenAPI JSON | `/v3/api-docs` on a service, or `http://localhost:8080/docs/<service>/v3/api-docs` |

To call protected endpoints from Swagger UI:
1. Run **Authentication → Log in** and copy the `accessToken`.
2. Click **Authorize**, paste the token (without `Bearer `) and confirm. It's remembered across page reloads.
3. Use **Try it out** on any endpoint. Requests go to the host that served the page, so through the gateway on port 8080.

Set `API_DOCS_ENABLED=false` on a service (and the gateway) to turn the spec and UI off, for example in production.

## Conventions for all services

- **Base URL:** clients call the **API Gateway**, `http://localhost:8080`, never a service port directly.
- **Authentication:** `Authorization: Bearer <accessToken>` on every request except `POST /api/auth/register`, `/api/auth/login` and `/api/auth/refresh`, and read-only `GET` requests to the product catalog and stock availability (`/api/products/**`, `/api/categories/**`, `/api/inventory/**`).
- **Internal APIs:** paths under `/internal/**` are for service-to-service calls (order-service reserving stock in inventory-service, payment-service confirming or refunding orders in order-service). The gateway does **not** route them, and they accept only **service tokens** (`ROLE_SERVICE`, signed with `SERVICE_JWT_SECRET`); a user token, even an admin's, gets 401. See [security](../architecture/security.md#service-to-service-tokens).
- **Events:** user-, order- and payment-service also publish domain events to RabbitMQ (exchange `shopsphere.events`) through a transactional outbox; notification-service consumes them and emails the customer. See [notification-service.md](notification-service.md#event-catalog).
- **Rate limits:** login/register/refresh allow 5 requests per minute per IP; other endpoints 20 per second (bursts of 40) per user, or per IP when not logged in. Over the limit you get **429 Too Many Requests**; check the `X-RateLimit-Remaining` response header.
- **Format:** JSON request and response bodies (`Content-Type: application/json`).
- **Errors:** RFC 9457 problem details (`application/problem+json`). Validation errors add an `errors` map:
  ```json
  {"type":"about:blank","title":"Bad Request","status":400,"detail":"Validation failed.","instance":"/api/auth/register",
   "errors":{"email":"must be a well-formed email address","password":"size must be between 8 and 72"}}
  ```
  Every error body also has a `traceId`, and every response through the gateway has an `X-Trace-Id` header. Quote it when reporting a problem; it finds the request in Grafana ([observability](../architecture/observability.md)).
- **Identifiers:** UUIDs.
- **Timestamps:** ISO-8601, e.g. `2026-11-24T10:46:57.275`.
- **Pagination:** `?page=0&size=20` (page numbers start at 0). The response looks like `{content, page, size, totalElements, totalPages}`.
- **Path prefixes by service** (the gateway's routing table):

| Prefix | Service |
|---|---|
| `/api/auth`, `/api/users`, `/api/addresses`, `/api/admin/users` | user-service |
| `/api/products`, `/api/categories`, `/api/admin/products`, `/api/admin/categories` | product-service |
| `/api/orders`, `/api/cart`, `/api/admin/orders` (+ `/internal/orders`, not via gateway) | order-service |
| `/api/inventory`, `/api/admin/inventory` (+ `/internal/inventory`, not via gateway) | inventory-service |
| `/api/payments`, `/api/admin/payments` | payment-service |
| `/api/notifications`, `/api/admin/notifications` | notification-service |

The [development guide](../development-guide.md#5-trying-the-api-with-curl) has ready-to-run curl examples.
