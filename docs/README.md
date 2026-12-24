# ShopSphere documentation

These pages describe what is implemented in ShopSphere so far: the architecture, security, database, APIs and how to run and test the system. They describe the code as it is in the repository, not plans. Planned work is marked as such.

| Document | What it covers |
|---|---|
| [architecture/README.md](architecture/README.md) | Components, ports, how requests flow, service discovery, central config, Maven and Docker layout, technology versions, design decisions |
| [architecture/security.md](architecture/security.md) | Authentication and authorization end to end: JWTs, the API Gateway filter, Spring Security in each service, roles, service-to-service tokens, secrets, known gaps |
| [architecture/observability.md](architecture/observability.md) | Distributed tracing (OpenTelemetry → Tempo), central logging (JSON logs → Alloy → Loki), metrics, Grafana, trace ids in responses |
| [database-design/README.md](database-design/README.md) | user-service schema (PostgreSQL), product-service collections and indexes (MongoDB), inventory-service schema and Flyway migrations (MySQL), order-service, payment-service and notification-service schemas (PostgreSQL + Flyway), the `outbox_events` tables, seed data |
| [api-documentation/README.md](api-documentation/README.md) | API index and conventions (gateway URL, error format, auth header) |
| [api-documentation/user-service.md](api-documentation/user-service.md) | Every user-service endpoint with request and response shapes |
| [api-documentation/product-service.md](api-documentation/product-service.md) | Every product-service endpoint: public catalog, product and category management |
| [api-documentation/inventory-service.md](api-documentation/inventory-service.md) | Every inventory-service endpoint: public availability, stock management, reservations for orders |
| [api-documentation/order-service.md](api-documentation/order-service.md) | Every order-service endpoint: cart, checkout, my orders, order administration, the order lifecycle and the internal API for payment-service |
| [api-documentation/payment-service.md](api-documentation/payment-service.md) | Every payment-service endpoint: paying for an order (idempotent), payment history, refunds, test cards |
| [api-documentation/notification-service.md](api-documentation/notification-service.md) | Domain events and the outbox, the event catalog, email notifications, retries and the dead-letter queue, notification log endpoints, Mailpit and the RabbitMQ UI |
| [end-to-end-testing.md](end-to-end-testing.md) | Step-by-step test of the whole system from a clean database, where each piece of data is stored, which emails arrive (Mailpit, RabbitMQ UI), and what to check in Grafana |
| [development-guide.md](development-guide.md) | Environment variables, running locally and with Docker, tests, troubleshooting |

---

## Status at a glance

| Area | Status |
|---|---|
| Monorepo, Maven build, Maven Wrapper | Done |
| Eureka Server (service discovery) | Done; all 7 client apps register |
| Config Server (centralized config) | Done; native filesystem backend reading `config-repo/` |
| API Gateway: routing | Done; routes `/api/**` to services through Eureka (`lb://`) |
| API Gateway: security | Done; validates JWTs, public catalog reads, blocks non-admins from `/api/admin/**`, rejects `..` paths, adds `X-User-*` headers |
| API Gateway: rate limiting | Done; Redis token buckets per route: 5/min per IP on auth endpoints, 20/s (burst 40) per user elsewhere, 429 when exceeded |
| API docs | Done; Swagger UI for all services at `http://localhost:8080/swagger-ui.html` |
| **user-service** | **Done**: registration, login, refresh tokens, profile, password change, address book, user administration, `UserRegistered` event via a transactional outbox, PostgreSQL + JPA, Spring Security, 27 tests |
| **product-service** | **Done**: public catalog (search, filters, sorting, paging, category tree), product and category management, MongoDB, Spring Security (JWT), 26 tests on a real MongoDB (Testcontainers) |
| **inventory-service** | **Done**: stock per product, restock and adjustments with an audit history, low-stock alerts, order reservations (reserve, confirm, release, automatic expiry; all-or-nothing; idempotent; no overselling), returns of refunded orders, first service-to-service call (product-service via Eureka), MySQL with Flyway migrations, `/internal` API restricted to service tokens, 25 tests on a real MySQL (Testcontainers) |
| **order-service** | **Done**: cart, checkout (current prices from product-service, address from user-service, all-or-nothing stock reservation in inventory-service with compensation on rollback), order history, admin lifecycle (ship, deliver, cancel, manual confirm), automatic expiry of unconfirmed orders, `/internal` API for payment-service (confirm on payment, refund before shipping), order events via a transactional outbox, PostgreSQL with Flyway migrations, 36 tests on a real PostgreSQL and RabbitMQ (Testcontainers) |
| **payment-service** | **Done**: pay for a PENDING order with a simulated card provider, idempotency keys, at most one live payment per order (database-enforced), order confirmation through order-service, automatic refund when the order expired meanwhile, reconciliation job for unconfirmed and stuck payments, admin refunds (order REFUNDED, stock returned), payment events via a transactional outbox, PostgreSQL with Flyway migrations, 24 tests on a real PostgreSQL (Testcontainers) |
| **notification-service** | **Done**: consumes the user, order and payment events from RabbitMQ, sends emails over SMTP (Mailpit in Docker), idempotent by event id, retry queue with a delay and a dead-letter queue, notification log with customer and admin endpoints, PostgreSQL with Flyway migrations, 16 tests on a real PostgreSQL and RabbitMQ (Testcontainers) |
| Docker Compose | All 9 apps, plus PostgreSQL (user-, order-, payment- and notification-service, separate containers), MongoDB (product-service), MySQL (inventory-service), Redis (gateway rate limits), RabbitMQ (events) and Mailpit (test SMTP server) |
| Service-to-service calls | REST through Eureka: inventory-service → product-service (user token relayed); order-service → user-service (user token relayed), product-service (public catalog) and inventory-service (service token signed with `SERVICE_JWT_SECRET`); payment-service → order-service (service token) |
| Messaging | Done; RabbitMQ topic exchange `shopsphere.events`, fed by transactional outboxes in user-, order- and payment-service (at-least-once, publisher confirms), consumed by notification-service |
| Caching | Not started (Redis is only used for rate limiting) |
| Observability | Done; OpenTelemetry tracing across gateway and services (Tempo), JSON logs collected by Alloy (Loki), metrics (Prometheus), Grafana at `http://localhost:3000`, `traceId` in error responses |
| CI/CD | Not started |

### Verification so far

- **Build and tests:** `./mvnw clean verify` builds all 9 modules. **175 tests** pass: user-service 27, product-service 26, order-service 36, inventory-service 25, payment-service 24, notification-service 16, api-gateway 19, and one context test each in eureka-server and config-server. The product-, inventory-, order-, payment- and notification-service tests and the gateway rate-limit tests need Docker (Testcontainers); without it they're skipped.
- **Events and notifications end to end:** with the whole Docker Compose stack running, through the gateway, all 9 event types (`UserRegistered`, `OrderPlaced`, `OrderCancelled`, `OrderExpired`, `OrderShipped`, `OrderDelivered`, `PaymentSucceeded`, `PaymentFailed`, `PaymentRefunded`) arrived as emails in Mailpit and were listed by `GET /api/notifications`. One trace in Tempo covers checkout → `outbox publish OrderPlaced` → `notification.events receive` → `send email OrderPlaced`.
- **payment-service end to end:** with the whole Docker Compose stack running, through the gateway:
  - checkout, then paying with `4242424242424242` gave SUCCEEDED, the order became CONFIRMED and the stock on hand dropped;
  - sending the same request again with the same `Idempotency-Key` returned 200 and the same payment;
  - a declined card gave FAILED, and a retry with a new key succeeded;
  - an admin refund made the order REFUNDED, wrote a `RETURNED` stock movement and put the stock back on hand;
  - refunding after the order had shipped was refused (409);
  - one payment trace in Tempo spans api-gateway → payment-service → order-service → inventory-service.
- **inventory-service end to end:** I ran it through the gateway with real MongoDB and MySQL containers:
  - Flyway applied the V1 migration;
  - inventory-service called product-service **through Eureka** with the admin's token relayed, and copied the product's SKU;
  - public availability worked without a token;
  - reserve gave 201, then 409 with the shortage when stock ran out, and confirm worked;
  - restock and the movement history were correct (20 − 15 + 30 = 35);
  - `/internal/**` returned 404 through the gateway;
  - with product-service down, creating inventory returned 503.

  This run also found a real bug that the unit tests couldn't see: the Eureka client picked up the load-balanced HTTP client, so the service never registered. It's fixed and covered by a regression test (see [architecture](architecture/README.md#5c-inventory-service-internal-design)).
- **product-service end to end:** I ran it through the gateway against the real, password-protected MongoDB container from `docker-compose.yml`:
  - public catalog reads worked without a token;
  - admin writes needed a token (401) and the right role (403 for a customer);
  - creating a category and a product, search, the price filter and the category tree all worked;
  - `/api/products/../admin/products` was rejected (400);
  - deleting a non-empty category was refused (409);
  - all 8 indexes were created, prices were stored as `Decimal128`, and `createdBy` was filled in from the JWT.
- **Full system run:** I started the whole system locally (Eureka, Config Server, gateway, user-service and product-service). All apps registered in Eureka and loaded their config from Config Server, and the gateway routed to every service.
- **Security through the gateway:** these were all confirmed:
  - requests without a token, with a forged token, or with a refresh token are rejected (401);
  - customers are blocked from admin endpoints (403);
  - register, login, refresh, profile, addresses and admin listing work;
  - calling user-service directly without a token is rejected (401).
- **Database used in those runs:** user-service ran on an in-memory H2 database. PostgreSQL itself is configured but was not part of either run.
- **Docker Compose:** the payment and notification end-to-end checks above ran on the full `docker compose up` stack.
