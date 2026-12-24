# Development guide

How to configure, run and test ShopSphere as it is today.

## 1. Prerequisites

| Tool | Notes |
|---|---|
| JDK 21 or newer | The code targets Java 21 |
| Docker Desktop | Needed for PostgreSQL, MongoDB, MySQL, RabbitMQ, Mailpit, the product-, inventory-, order-, payment- and notification-service tests (Testcontainers) and running the whole stack in containers |
| Git Bash (on Windows) | Recommended for the curl examples |
| Maven | Not needed; use the wrapper (`./mvnw`, or `mvnw.cmd` on Windows) |

## 2. Environment variables

No secret is committed to the repository. Every credential comes from the environment, or from `docker/.env` when you use Docker Compose.

| Variable | Used by | Required | Default | Purpose |
|---|---|---|---|---|
| `JWT_SECRET` | user-service, product-service, inventory-service, order-service, payment-service, notification-service, api-gateway | **yes** | none | Base64 HMAC key for user tokens, at least 256 bits. **Same value in all seven.** Generate with `openssl rand -base64 48` |
| `SERVICE_JWT_SECRET` | order-service (signs for inventory, verifies from payment), inventory-service (verifies), payment-service (signs) | **yes** | none | Base64 HMAC key for service tokens on the `/internal` APIs of inventory- and order-service, at least 256 bits. **Same value in all three, different from `JWT_SECRET`.** Generate the same way |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | inventory-service | user and password **yes** | URL: `jdbc:mysql://localhost:3306/shopsphere_inventory?allowPublicKeyRetrieval=true&useSSL=false` | MySQL connection (the same variable names as user-service, set per process) |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | order-service | user and password **yes** | URL: `jdbc:postgresql://localhost:5433/shopsphere_orders` | PostgreSQL connection to `order-db` (host port 5433) |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | payment-service | user and password **yes** | URL: `jdbc:postgresql://localhost:5434/shopsphere_payments` | PostgreSQL connection to `payment-db` (host port 5434) |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | notification-service | user and password **yes** | URL: `jdbc:postgresql://localhost:5435/shopsphere_notifications` | PostgreSQL connection to `notification-db` (host port 5435) |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | user-service, order-service, payment-service (publish), notification-service (consume) | no | `localhost`, `5672`, `guest`, `guest` | RabbitMQ connection. In Docker the user comes from `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` in `docker/.env` (`guest` only works from localhost) |
| `MAIL_HOST`, `MAIL_PORT` | notification-service | no | `localhost`, `1025` | SMTP server (Mailpit in Docker: `mailpit`, `1025`) |
| `PRODUCT_SERVICE_URL` | inventory-service, order-service | no | `http://product-service` (Eureka name) | Where product-service is called |
| `USER_SERVICE_URL`, `INVENTORY_SERVICE_URL` | order-service | no | `http://user-service`, `http://inventory-service` (Eureka names) | Where user-service and inventory-service are called |
| `ORDER_SERVICE_URL` | payment-service | no | `http://order-service` (Eureka name) | Where order-service's `/internal` API is called |
| `MONGODB_URI` | product-service | no | `mongodb://localhost:27017/shopsphere_products` | MongoDB connection string; include credentials if the server needs them, e.g. `mongodb://user:pass@localhost:27017/shopsphere_products?authSource=admin` |
| `DB_URL` | user-service | no | `jdbc:postgresql://localhost:5432/shopsphere_users` | JDBC URL |
| `DB_USERNAME`, `DB_PASSWORD` | user-service | **yes** | none | Database credentials |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | user-service | no | empty | Creates the first admin at startup if both are set |
| `EUREKA_URL` | gateway, all services | no | `http://localhost:8761/eureka/` | Eureka address |
| `CONFIG_SERVER_URL` | gateway, all services | no | `http://localhost:8888` | Config Server address |
| `CONFIG_REPO_LOCATION` | config-server | no | `file:../../config-repo/` | Where the config files live |
| `EUREKA_HOSTNAME` | eureka-server | no | `localhost` | Eureka instance hostname |

In Docker Compose, `docker/.env` provides `USER_DB_USERNAME`, `USER_DB_PASSWORD`, `PRODUCT_DB_USERNAME`, `PRODUCT_DB_PASSWORD`, `INVENTORY_DB_USERNAME`, `INVENTORY_DB_PASSWORD`, `ORDER_DB_USERNAME`, `ORDER_DB_PASSWORD`, `PAYMENT_DB_USERNAME`, `PAYMENT_DB_PASSWORD`, `NOTIFICATION_DB_USERNAME`, `NOTIFICATION_DB_PASSWORD`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `REDIS_PASSWORD`, `JWT_SECRET`, `SERVICE_JWT_SECRET`, `ADMIN_EMAIL` and `ADMIN_PASSWORD`. Compose maps them onto the variables above; for example, it builds `MONGODB_URI` from the product DB credentials. Keep `PRODUCT_DB_PASSWORD` URL-safe (letters and digits, e.g. `openssl rand -hex 16`), because it becomes part of a connection URL. The template is `docker/.env.example`.

## 3. Running with Docker Compose (whole stack)

```bash
./mvnw clean package -DskipTests        # build the jars that the Dockerfiles copy
cd docker
cp .env.example .env                    # then fill in values (secrets!)
docker compose up --build -d
docker compose ps                       # 20 containers
# Grafana (traces, logs, metrics): http://localhost:3000
# Mailpit (emails sent by notification-service): http://localhost:8025
# RabbitMQ management UI: http://localhost:15672 (RABBITMQ_USERNAME / RABBITMQ_PASSWORD from docker/.env)
docker compose logs -f user-service
docker compose down                     # stop (data kept in the *-db-data volumes)
docker compose down -v                  # stop and delete database data
```

After a code change, rebuild the jars, then run `docker compose up --build -d` again.

## 4. Running applications individually

Start them in this order: **Eureka → Config Server → services → API Gateway**. Each command runs from the project root:

```bash
./mvnw -f infrastructure/eureka-server/pom.xml spring-boot:run
./mvnw -f infrastructure/config-server/pom.xml spring-boot:run

# user-service needs PostgreSQL (e.g. `cd docker && docker compose up -d user-db`) and these variables:
export DB_USERNAME=... DB_PASSWORD=... JWT_SECRET=... ADMIN_EMAIL=... ADMIN_PASSWORD=...
./mvnw -f services/user-service/pom.xml spring-boot:run

# product-service needs MongoDB (e.g. `cd docker && docker compose up -d product-db`) and JWT_SECRET:
export MONGODB_URI="mongodb://<PRODUCT_DB_USERNAME>:<PRODUCT_DB_PASSWORD>@localhost:27017/shopsphere_products?authSource=admin"
./mvnw -f services/product-service/pom.xml spring-boot:run

# inventory-service needs MySQL (e.g. `cd docker && docker compose up -d inventory-db`), JWT_SECRET and SERVICE_JWT_SECRET;
# Flyway creates the tables on first start. product-service must be running to create inventory records.
export DB_USERNAME=<INVENTORY_DB_USERNAME> DB_PASSWORD=<INVENTORY_DB_PASSWORD> SERVICE_JWT_SECRET=...
./mvnw -f services/inventory-service/pom.xml spring-boot:run

# order-service needs PostgreSQL on port 5433 (e.g. `cd docker && docker compose up -d order-db`), JWT_SECRET and
# SERVICE_JWT_SECRET (same value as inventory-service). Checkout needs user-, product- and inventory-service running.
export DB_USERNAME=<ORDER_DB_USERNAME> DB_PASSWORD=<ORDER_DB_PASSWORD> SERVICE_JWT_SECRET=...
./mvnw -f services/order-service/pom.xml spring-boot:run

# payment-service needs PostgreSQL on port 5434 (e.g. `cd docker && docker compose up -d payment-db`), JWT_SECRET and
# SERVICE_JWT_SECRET (same value as order-service). Paying needs order-service (and through it inventory-service) running.
export DB_USERNAME=<PAYMENT_DB_USERNAME> DB_PASSWORD=<PAYMENT_DB_PASSWORD> SERVICE_JWT_SECRET=...
./mvnw -f services/payment-service/pom.xml spring-boot:run

# user-, order- and payment-service publish domain events to RabbitMQ (`cd docker && docker compose up -d rabbitmq`);
# export RABBITMQ_USERNAME/RABBITMQ_PASSWORD for them. Without RabbitMQ they still work; events wait in their outbox.

# notification-service needs PostgreSQL on port 5435 (`docker compose up -d notification-db`), RabbitMQ,
# an SMTP server (`docker compose up -d mailpit`) and JWT_SECRET.
export DB_USERNAME=<NOTIFICATION_DB_USERNAME> DB_PASSWORD=<NOTIFICATION_DB_PASSWORD> RABBITMQ_USERNAME=... RABBITMQ_PASSWORD=...
./mvnw -f services/notification-service/pom.xml spring-boot:run

export JWT_SECRET=...                                            # same value as user-service
./mvnw -f infrastructure/api-gateway/pom.xml spring-boot:run
```

You can also run the `*Application` main classes from your IDE. Install the Lombok plugin so the IDE sees the generated getters and setters.

### Ports and health checks

| App | URL |
|---|---|
| API Gateway | http://localhost:8080/actuator/health |
| user-service | http://localhost:8081/actuator/health |
| product / order / inventory / payment / notification | ports 8082–8086, `/actuator/health` |
| Eureka dashboard | http://localhost:8761 |
| Config Server | http://localhost:8888/actuator/health, e.g. http://localhost:8888/user-service/default |
| Mailpit inbox | http://localhost:8025 |
| RabbitMQ management UI | http://localhost:15672 |

## 5. Trying the API with curl

Run these in Git Bash. In Windows PowerShell 5.1, `curl` is an alias for `Invoke-WebRequest`.

```bash
BASE=http://localhost:8080

# register + login
curl -s -X POST $BASE/api/auth/register -H "Content-Type: application/json" \
  -d '{"firstName":"Ann","lastName":"Lee","email":"ann@example.com","password":"Secret123"}'
TOKEN=$(curl -s -X POST $BASE/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"ann@example.com","password":"Secret123"}' | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')

# authenticated calls
curl -s $BASE/api/users/me -H "Authorization: Bearer $TOKEN"
curl -s -X POST $BASE/api/addresses -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"addressLine":"1 Main St","city":"Austin","country":"US","addressType":"HOME"}'

# should fail
curl -i $BASE/api/users/me                                         # 401
curl -i $BASE/api/admin/users -H "Authorization: Bearer $TOKEN"    # 403 (customer)
```

Product catalog (log in as the admin from `docker/.env` first):

```bash
ADMIN=$(curl -s -X POST $BASE/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"admin@shopsphere.local","password":"<ADMIN_PASSWORD>"}' | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')

CAT=$(curl -s -X POST $BASE/api/admin/categories -H "Authorization: Bearer $ADMIN" -H "Content-Type: application/json" \
  -d '{"name":"Laptops"}' | sed -E 's/.*"id":"([^"]+)".*/\1/')

curl -s -X POST $BASE/api/admin/products -H "Authorization: Bearer $ADMIN" -H "Content-Type: application/json" \
  -d "{\"sku\":\"LAP-1\",\"name\":\"Acme Book 14\",\"brand\":\"Acme\",\"categoryId\":\"$CAT\",\"price\":999.99,\"status\":\"ACTIVE\",\"tags\":[\"laptop\"]}"

curl -s "$BASE/api/products?q=acme&sort=PRICE_ASC"      # public, no token
curl -s $BASE/api/categories                            # public category tree
```

Inventory (use a product id from the step above):

```bash
PID=<product id>
curl -s -X POST $BASE/api/admin/inventory -H "Authorization: Bearer $ADMIN" -H "Content-Type: application/json" \
  -d "{\"productId\":\"$PID\",\"initialQuantity\":20}"
curl -s $BASE/api/inventory/products/$PID                                   # public availability
curl -s -X POST $BASE/api/admin/inventory/$PID/restock -H "Authorization: Bearer $ADMIN" \
  -H "Content-Type: application/json" -d '{"quantity":10,"reason":"Delivery"}'
curl -s "$BASE/api/admin/inventory/$PID/movements" -H "Authorization: Bearer $ADMIN"   # history
```

Reservations under `/internal` are called by order-service with a **service token** (and order-service's own `/internal/orders` by payment-service); a user token, even `$ADMIN`, gets 401 there. To call them by hand, mint a service token with the script in [inventory-service.md](api-documentation/inventory-service.md#reservations-for-services-direct-to-port-8084-service-token).

Cart and order (as the customer `$TOKEN`, with the product above in stock):

```bash
ADDR=$(curl -s $BASE/api/addresses -H "Authorization: Bearer $TOKEN" | sed -E 's/.*"id":"([^"]+)".*/\1/')
curl -s -X PUT $BASE/api/cart/items/$PID -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"quantity":2}'
ORDER=$(curl -s -X POST $BASE/api/orders/checkout -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d "{\"addressId\":\"$ADDR\"}" | sed -E 's/^\{"id":"([^"]+)".*/\1/')           # PENDING; stock reserved
curl -s -X POST $BASE/api/payments -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: pay-$ORDER" \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$ORDER\",\"card\":{\"number\":\"4242424242424242\",\"expiryMonth\":12,\"expiryYear\":2030,\"cvc\":\"123\"}}"
                                                                                      # SUCCEEDED; order CONFIRMED
curl -s $BASE/api/orders -H "Authorization: Bearer $TOKEN"                            # my orders
```

Notifications (a second or two after the steps above; the emails themselves are in Mailpit at http://localhost:8025):

```bash
curl -s $BASE/api/notifications -H "Authorization: Bearer $TOKEN"                     # welcome, order placed, payment received
curl -s "$BASE/api/admin/notifications?status=FAILED" -H "Authorization: Bearer $ADMIN"
```

The full endpoint lists are in [user-service.md](api-documentation/user-service.md), [product-service.md](api-documentation/product-service.md), [inventory-service.md](api-documentation/inventory-service.md), [order-service.md](api-documentation/order-service.md), [payment-service.md](api-documentation/payment-service.md) and [notification-service.md](api-documentation/notification-service.md).

## 6. Tests

```bash
./mvnw clean verify                                    # build and test all modules (175 tests)
./mvnw -f services/user-service/pom.xml test           # one module
```

| Module | Tests | What they cover |
|---|---:|---|
| user-service | 27 | `AuthAndProfileApiTests` (8): registration, duplicates, validation, login, token checks (missing, tampered, refresh used as access), refresh, profile update, password change, public health endpoint. `AddressApiTests` (5): default-address rules, update and delete, ownership isolation, validation, authentication. `AdminUserApiTests` (5): customer blocked, listing and paging limits, disabling blocks login and tokens, role changes, manager is read-only, admin self-protection, delete. `UserEntityMappingTests` (2): JPA mapping and email uniqueness. `ApiDocsTests` (2): OpenAPI spec and Swagger UI are public. `TraceIdProblemAdviceTests` (3): `traceId` added to error bodies. `UserEventsTests` (1): registration records one `UserRegistered` outbox event. Context-load test (1) |
| product-service | 26 | `CatalogApiTests` (9): only ACTIVE products public, category filter includes subcategories, text/brand/price/tag filters, regex input treated literally, sorting and paging, invalid parameters, details by id and slug, category tree hides inactive subtrees, writes not public. `AdminProductApiTests` (7): role checks, normalization and audit fields, unique slugs, duplicate SKU, validation, update keeps slug, status changes, admin listing by status, admin-only delete. `AdminCategoryApiTests` (4): unique slugs, unknown parent and cycle rejection, only empty categories deletable, role checks. `ApiDocsTests` (2): OpenAPI spec and Swagger UI are public. `TraceIdProblemAdviceTests` (3): `traceId` added to error bodies. Context-load test (1) |
| inventory-service | 25 | `AdminInventoryApiTests` (7): create with product data from the (mocked) product-service, duplicates, unknown product (400), product-service down (503), validation, restock/adjust with history, can't remove reserved stock, low-stock listing, role checks. `ReservationApiTests` (11): reserve → confirm flow with stock math and history, release, return of a confirmed reservation (stock back on hand, `RETURNED` movement, repeat is a no-op, 409 for other states), all-or-nothing on shortage (409 + `unavailable`), idempotent repeats, expiry, **20 concurrent reservations for 5 units → exactly 5 succeed**, token and validation checks, `/internal` accepts only service tokens (user and admin tokens get 401, a service token gets 401 on normal APIs), public batch availability, admin reservation listing and release. `InventoryServiceApplicationTests` (2): Flyway + Hibernate validation on MySQL; only the qualified RestClient builder is load-balanced (regression test). `ApiDocsTests` (2): OpenAPI spec and Swagger UI are public. `TraceIdProblemAdviceTests` (3): `traceId` added to error bodies. |
| order-service | 36 | `CartApiTests` (6): token required, empty cart, add and update with totals, unavailable products / bad quantities / mixed currencies rejected, remove and clear, carts are per user. `OrderApiTests` (8): checkout uses current prices and empties the cart; empty cart, missing address and no token rejected; short stock → 409 with the cart kept and no order; product no longer sold; ownership isolation (404); customer cancels once; admin lifecycle including forbidden roles, invalid transitions and the status filter; expiry releases stock. `InternalOrderApiTests` (5): `/internal/orders` accepts only service tokens; payment-succeeded confirms once and repeats are no-ops; cancelled or expired orders can't be paid (409); refund only before shipping, with the stock returned; inventory refusing the return keeps the order CONFIRMED. `InventoryClientTests` (5, `MockRestServiceServer`): service-token claims and reuse, reserve body and header, 409 → shortages, release 404 ignored / confirm 409 reported, 401/500 → 503. `OrderServiceApplicationTests` (2): context loads (Flyway + Hibernate validation on PostgreSQL); only the qualified RestClient builder is load-balanced. `ApiDocsTests` (2): OpenAPI spec and Swagger UI are public. `TraceIdProblemAdviceTests` (3): `traceId` added to error bodies. `OrderEventsTests` (4): checkout records `OrderPlaced` with items and email; ship, deliver and cancel record their events; expiry records `OrderExpired`; a failed checkout records nothing. `OutboxPublisherTests` (1, RabbitMQ via Testcontainers): pending events are published to `shopsphere.events` and marked sent. |
| payment-service | 24 | `PaymentApiTests` (10): a successful payment confirms the order and the response has no card number; idempotent replay with the same key, key reused for another order and a second key on the same order (409); declined card then retry with a new key; validation (missing key, Luhn, expiry); only the owner can pay, only PENDING orders; automatic refund when order-service answers 409; reconciliation after an order-service outage; stuck PROCESSING → FAILED; admin refund rules (403 for customers, 409 for non-succeeded payments and shipped orders, repeat is a no-op); listing and admin filters. `OrderClientTests` (3, `MockRestServiceServer`): service token on order reads, 404 → not found and 5xx → 503, 409 carries order-service's message. `PaymentServiceApplicationTests` (2): context loads (Flyway + Hibernate validation on PostgreSQL); only the qualified RestClient builder is load-balanced. `ApiDocsTests` (2): OpenAPI spec and Swagger UI are public. `TraceIdProblemAdviceTests` (3): `traceId` added to error bodies. `PaymentEventsTests` (4): succeeded and refunded payments record events with the customer's email; a declined card records `PaymentFailed`; the automatic refund records both events; rejected requests record nothing. |
| notification-service | 16 | `NotificationFlowTests` (6, PostgreSQL and RabbitMQ via Testcontainers, mail sender mocked): an `OrderPlaced` event is emailed and logged; a duplicate event is emailed once; a transient mail failure is retried until SENT (`attempts` 3); a permanent failure ends in the DLQ with a FAILED row; an unreadable message goes straight to the DLQ; events without a template or recipient are SKIPPED. `NotificationApiTests` (4): customers list only their own notifications, someone else's gives 404, anonymous users and customers are kept out of the admin API, admin filters by status, type and user. `ApiDocsTests` (2). `TraceIdProblemAdviceTests` (3). Context-load test (1) |
| api-gateway | 19 | `JwtAuthenticationFilterTests` (10): public auth paths, public API docs, public catalog GETs (but not writes or lookalike paths), catalog admin paths, `..` rejection (also percent-encoded), missing, expired, wrong-type, wrong-issuer and wrong-key tokens, header forwarding, anti-spoofing, admin-path roles. `RateLimitConfigTests` (5): key per user id or IP, auth route keyed by IP, `X-Forwarded-For` only behind trusted proxies. `RateLimitIntegrationTests` (3, Redis via Testcontainers): login burst of 5 then 429, separate buckets per user, IP limits and rate-limit headers. Context-load test (1) |
| eureka-server, config-server | 1 each | Application context loads |

How the tests are set up:
- **user-service:** tests use `src/test/resources/application.yml`. This file **replaces** the main config during tests: H2 in-memory database, Config Server and Eureka turned off, a test-only JWT key and a seeded test admin. HTTP tests use MockMvc against the real security filter chain.
- **product-service:** tests start a real MongoDB 8 container with **Testcontainers**. One container is shared by all test classes, and collections are emptied before each test. Tests mint their own JWTs with a test-only key. The first run downloads the `mongo:8.0` image, which can take a minute or two. **Without Docker, these tests are skipped, not failed.**
- **inventory-service:** tests start a real MySQL 8.4 container, so the Flyway migration and Hibernate's schema validation run exactly as in production. `ProductClient` is replaced by a Mockito mock (`@MockitoBean`), so no product-service is needed. The expiry job is turned off in tests; they call the expiry method directly.
- **order-service:** tests start a real PostgreSQL 17 container (`postgres:17-alpine`), so the Flyway migration and Hibernate's schema validation run as in production. `ProductClient`, `UserClient` and `InventoryClient` are `@MockitoBean`s in the API tests, so no other service is needed; `InventoryClientTests` checks the real `InventoryClient` against `MockRestServiceServer`. The expiry job is turned off in tests; they call the expiry method directly.
- **payment-service:** tests start a real PostgreSQL 17 container (`postgres:17-alpine`). `OrderClient` is a `@MockitoBean`, so no order-service is needed; the real `FakePaymentProvider` runs, so test cards behave as documented. `OrderClientTests` checks the real `OrderClient` against `MockRestServiceServer`. The reconciliation job is turned off in tests; they call it directly.
- **Outbox in the publishers:** the outbox publisher is turned off (`outbox.publisher.enabled: false`) in the API tests, which check the rows in `outbox_events` instead; order-service's `OutboxPublisherTests` runs the real publisher against a RabbitMQ container (`rabbitmq:4.1-management-alpine`).
- **notification-service:** tests start PostgreSQL 17 and RabbitMQ 4.1 containers; the queues, retry and dead-letter routing run for real. `JavaMailSender` is a `@MockitoBean`, so tests can make sending fail on purpose. The test configuration shortens the retry delay to 500 ms and allows 2 retries.
- **api-gateway:** the filter tests call the `GlobalFilter` directly with `MockServerWebExchange`, so they need no running services.

## 7. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `security.jwt.secret is not set` at startup | Set `JWT_SECRET` for user-service **and** the gateway |
| `security.jwt.service-secret (SERVICE_JWT_SECRET) is not set` | Set `SERVICE_JWT_SECRET` for order-, inventory- and payment-service |
| Checkout returns 503 | user-, product- or inventory-service isn't running or isn't in Eureka yet |
| Checkout returns 503 and inventory-service logs 401 for `/internal` | order-service and inventory-service have different `SERVICE_JWT_SECRET` values |
| Paying returns 503 and order-service logs 401 for `/internal` | payment-service and order-service have different `SERVICE_JWT_SECRET` values; otherwise order-service isn't running or isn't in Eureka yet |
| A payment is SUCCEEDED but `orderConfirmed` is false | order-service was unreachable after the charge; the reconciliation job retries every minute |
| `security.jwt.secret must decode to at least 256 bits` | Generate a longer key: `openssl rand -base64 48` |
| Gateway returns 401 for every token | The gateway and user-service have different `JWT_SECRET` values |
| Gateway accepts the token but product-service returns 401 | product-service has a different `JWT_SECRET` |
| product-service: `Timed out ... while waiting for a server` / authentication failed | MongoDB isn't running, or `MONGODB_URI` is missing the credentials or `?authSource=admin` |
| product-service tests show "Skipped" | Docker isn't running, so Testcontainers can't start MongoDB |
| inventory-service: creating inventory returns 503 | product-service isn't running or isn't registered in Eureka yet (wait about 30 seconds after it starts) |
| A service never appears in Eureka | Check its log for "No servers available for service: localhost". That means the Eureka client is using a `@LoadBalanced` RestClient.Builder; keep a plain `@Primary` builder as in inventory-service's `HttpClientConfig` |
| Flyway: "Validate failed: Migrations have failed validation" / checksum mismatch | A migration that already ran was edited. Revert it and add a new `V<n>__...sql` instead |
| MySQL: "Public Key Retrieval is not allowed" | Keep `allowPublicKeyRetrieval=true&useSSL=false` in `DB_URL` for local, non-TLS MySQL |
| Port 3306 already in use | Stop the local MySQL, or change the published port in `docker-compose.yml` |
| Port 27017 already in use | Stop the local MongoDB, or change the published port in `docker-compose.yml` |
| Gateway returns 503 right after startup | It hasn't seen the service in Eureka yet; wait about 30 seconds |
| `Could not resolve placeholder 'DB_USERNAME'` or a connection error | Set the DB variables and start PostgreSQL |
| Port 5432 already in use | Stop the local PostgreSQL, or change the published port in `docker-compose.yml` (`order-db` uses 5433, `payment-db` 5434, `notification-db` 5435) |
| Lombok compile error `EndPosTable` | You're on an old Lombok with a new JDK. The project pins 1.18.48; don't downgrade it |
| No email arrives in Mailpit | Check `GET /api/admin/notifications` for the row: SKIPPED means no template or no address; FAILED means it is in `notification.events.dlq` (see `x-failure-reason` in the RabbitMQ UI). No row at all: is notification-service running, and are events stuck in `outbox_events` (`published_at` null, `last_error` set) because RabbitMQ is unreachable? |
| Events pile up in `shopsphere.events.unrouted` | They were published while no queue was bound, e.g. before notification-service had ever started. Start it; later events are routed normally |
| `ACCESS_REFUSED` / authentication failed connecting to RabbitMQ | `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` don't match the broker's user (set when the `rabbitmq-data` volume was first created) |
| `PRECONDITION_FAILED - inequivalent arg 'x-message-ttl'` at notification-service startup | `notification.retry-delay` was changed after the retry queue existed. Delete `notification.events.retry` in the RabbitMQ UI and restart |
| `curl` in PowerShell behaves oddly | Use Git Bash, or `curl.exe` |
