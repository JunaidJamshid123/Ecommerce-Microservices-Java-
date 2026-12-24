# Architecture

ShopSphere is an e-commerce backend built as **Spring Boot microservices**. Each business area is its own Spring Boot application with its own build, port and (eventually) database. Three Spring Cloud infrastructure services handle service discovery, centralized configuration and the single entry point for clients.

## 1. Components

```mermaid
flowchart TB
    client["Client (web / mobile / curl)"]

    subgraph infra["Infrastructure"]
        gw["API Gateway :8080<br/>Spring Cloud Gateway (WebFlux)<br/>JWT validation"]
        eureka["Eureka Server :8761<br/>service registry"]
        config["Config Server :8888<br/>native backend"]
    end

    subgraph services["Business services (Spring MVC)"]
        user["user-service :8081<br/>IMPLEMENTED"]
        product["product-service :8082<br/>IMPLEMENTED"]
        order["order-service :8083<br/>IMPLEMENTED"]
        inventory["inventory-service :8084<br/>IMPLEMENTED"]
        payment["payment-service :8085<br/>IMPLEMENTED"]
        notification["notification-service :8086<br/>IMPLEMENTED"]
    end

    userdb[("PostgreSQL<br/>shopsphere_users")]
    productdb[("MongoDB<br/>shopsphere_products")]
    inventorydb[("MySQL<br/>shopsphere_inventory")]
    orderdb[("PostgreSQL<br/>shopsphere_orders")]
    paymentdb[("PostgreSQL<br/>shopsphere_payments")]
    notificationdb[("PostgreSQL<br/>shopsphere_notifications")]
    rabbit{{"RabbitMQ<br/>exchange shopsphere.events"}}
    mailpit["Mailpit (SMTP) :1025<br/>inbox UI :8025"]
    repo[/"config-repo/*.yml"/]

    client -->|"HTTP + Bearer token"| gw
    gw -->|"lb://service-name"| user & product & order & inventory & payment & notification
    gw -. "register / fetch registry" .-> eureka
    services -. "register" .-> eureka
    gw -. "fetch config at startup" .-> config
    services -. "fetch config at startup" .-> config
    config --> repo
    user --> userdb
    product --> productdb
    inventory --> inventorydb
    order --> orderdb
    payment --> paymentdb
    inventory -. "REST via Eureka<br/>(token relayed)" .-> product
    order -. "REST via Eureka<br/>(user token relayed)" .-> user
    order -. "REST via Eureka<br/>(public catalog)" .-> product
    order -. "REST via Eureka<br/>(service token)" .-> inventory
    payment -. "REST via Eureka<br/>(service token)" .-> order
    notification --> notificationdb
    user & order & payment == "domain events (outbox)" ==> rabbit
    rabbit == "queue notification.events" ==> notification
    notification -- "email" --> mailpit
```

| Application | Port | Module path | Main package | Role |
|---|---:|---|---|---|
| API Gateway | 8080 | `infrastructure/api-gateway` | `com.shopsphere.gateway` | Single entry point: routing, JWT authentication, admin-path authorization |
| Eureka Server | 8761 | `infrastructure/eureka-server` | `com.shopsphere.eureka` | Service registry (`@EnableEurekaServer`) |
| Config Server | 8888 | `infrastructure/config-server` | `com.shopsphere.config` | Serves `config-repo/` (`@EnableConfigServer`, `native` profile) |
| user-service | 8081 | `services/user-service` | `com.shopsphere.user` | Users, roles, addresses, authentication, token issuing |
| product-service | 8082 | `services/product-service` | `com.shopsphere.product` | Product catalog and categories |
| order-service | 8083 | `services/order-service` | `com.shopsphere.order` | Shopping carts, checkout, orders and their lifecycle |
| inventory-service | 8084 | `services/inventory-service` | `com.shopsphere.inventory` | Stock levels and order reservations |
| payment-service | 8085 | `services/payment-service` | `com.shopsphere.payment` | Payments for orders (simulated card provider), refunds |
| notification-service | 8086 | `services/notification-service` | `com.shopsphere.notification` | Emails for domain events (RabbitMQ consumer), notification log |
| PostgreSQL (`user-db`) | 5432 | Docker only | | user-service database |
| MongoDB (`product-db`) | 27017 | Docker only | | product-service database |
| MySQL (`inventory-db`) | 3306 | Docker only | | inventory-service database |
| PostgreSQL (`order-db`) | 5433 (container 5432) | Docker only | | order-service database |
| PostgreSQL (`payment-db`) | 5434 (container 5432) | Docker only | | payment-service database |
| PostgreSQL (`notification-db`) | 5435 (container 5432) | Docker only | | notification-service database |
| RabbitMQ (`rabbitmq`) | 5672 AMQP, 15672 management UI (localhost only) | Docker only | | Event bus: exchange `shopsphere.events` |
| Mailpit (`mailpit`) | 1025 SMTP, 8025 inbox UI (localhost only) | Docker only | | Fake SMTP server that catches every email (development only) |
| Redis (`redis`) | 6379 | Docker only | | API Gateway rate-limit counters |
| Grafana LGTM (`lgtm`) | 3000, 4317, 4318 | Docker only | | Grafana, Tempo, Loki, Prometheus, OpenTelemetry collector ([observability](observability.md)) |
| Grafana Alloy (`alloy`) | 12345 | Docker only | | Ships all container logs to Loki |

Every application exposes only one Actuator endpoint over HTTP: `GET /actuator/health` (`management.endpoints.web.exposure.include: health`).

## 2. Request flow

### 2.1 A protected request

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant G as API Gateway
    participant E as Eureka
    participant U as user-service
    participant DB as PostgreSQL

    C->>G: GET /api/users/me<br/>Authorization: Bearer <access token>
    G->>G: Remove client-sent X-User-* headers
    G->>G: Validate JWT (signature, expiry, issuer, type=ACCESS)
    alt token missing or invalid
        G-->>C: 401 problem+json
    end
    G->>E: Resolve "user-service" (cached registry)
    G->>U: Forward request + X-User-Id/Email/Roles + Authorization
    U->>U: JwtAuthenticationFilter validates token again
    U->>DB: Load user + roles by id (disabled/deleted users rejected)
    U->>DB: Business query
    U-->>G: 200 JSON
    G-->>C: 200 JSON
```

### 2.2 Public catalog requests

`GET`/`HEAD` requests to `/api/products/**`, `/api/categories/**` and `/api/inventory/**` (stock availability) are public. The gateway forwards them without checking for a token and without adding `X-User-*` headers. product-service also allows these reads without authentication, but it only ever returns ACTIVE products and active categories.

### 2.3 Login

`POST /api/auth/login` is one of the three public auth paths, so the gateway forwards it without a token. user-service checks the email and password with Spring Security's `DaoAuthenticationProvider` (BCrypt) and returns an access token and a refresh token. See [security.md](security.md) for the full token lifecycle.

### 2.4 Gateway routing table

These routes are defined in `infrastructure/api-gateway/src/main/resources/application.yml` under `spring.cloud.gateway.server.webflux.routes`. Paths are forwarded unchanged, except the `/docs/<service>/v3/api-docs` routes for Swagger UI, which strip the `/docs/<service>` prefix. Every route has a Redis-backed rate limiter (see [security §4.1](security.md#41-rate-limiting)).

| Route id | Predicate (paths) | URI |
|---|---|---|
| user-auth | `/api/auth/**` (own route so it can have a stricter rate limit) | `lb://user-service` |
| user-service | `/api/users/**`, `/api/addresses/**`, `/api/admin/users/**` | `lb://user-service` |
| product-service | `/api/products/**`, `/api/categories/**`, `/api/admin/products/**`, `/api/admin/categories/**` | `lb://product-service` |
| order-service | `/api/orders/**`, `/api/cart/**`, `/api/admin/orders/**` (**not** `/internal/**`) | `lb://order-service` |
| inventory-service | `/api/inventory/**`, `/api/admin/inventory/**` (**not** `/internal/**`) | `lb://inventory-service` |
| payment-service | `/api/payments/**`, `/api/admin/payments/**` | `lb://payment-service` |
| notification-service | `/api/notifications/**`, `/api/admin/notifications/**` | `lb://notification-service` |
| user-service-docs, product-service-docs, inventory-service-docs, order-service-docs, payment-service-docs, notification-service-docs | `/docs/<service>/v3/api-docs` | `lb://<service>` |

- **`lb://` URIs:** `lb://<name>` makes the gateway look up the instances of `<name>` in Eureka and spread requests across them with Spring Cloud LoadBalancer. Running several copies of a service needs no gateway change.
- **Unmatched paths:** a path that matches no route gets the gateway's own 404.
- **Service not yet visible:** if a service is registered but not yet in the gateway's local copy of the registry, the request gets 503. The copy refreshes about every 30 seconds.

## 3. Service discovery (Eureka)

- **Eureka Server:** `register-with-eureka: false` and `fetch-registry: false`, because it is the registry itself. Its hostname comes from `EUREKA_HOSTNAME` (default `localhost`; `eureka-server` in Docker).
- **Clients:** the gateway and all 6 services include `spring-cloud-starter-netflix-eureka-client` and register under their `spring.application.name`.
  - They find the server at `eureka.client.service-url.defaultZone: ${EUREKA_URL:http://localhost:8761/eureka/}`.
  - `eureka.instance.prefer-ip-address: true` makes instances register by IP address, which works inside Docker networks where container hostnames aren't resolvable.
- **Dashboard:** http://localhost:8761.

## 4. Centralized configuration (Config Server)

- **Backend:** the `native` profile serves YAML files from the filesystem, from `${CONFIG_REPO_LOCATION:file:../../config-repo/}`. The relative default works when the server runs from `infrastructure/config-server/`. In Docker, `config-repo/` is mounted read-only at `/config-repo/`.
- **Clients:** every client imports `optional:configserver:${CONFIG_SERVER_URL:http://localhost:8888}`. Because the import is **optional**, a service still starts if the Config Server is down; it just runs with its local `application.yml`.
- **What `config-repo/` contains today:**
  - `application.yml`, shared by every client. It only sets `management.endpoints.web.exposure.include: health`.
  - One file per business service (`user-service.yml`, ...). These are placeholders with comments only and no settings yet.
- **Secrets:** no secrets are stored in `config-repo/`. Credentials and the JWT secret come from environment variables (see the [development guide](../development-guide.md)).

## 5. user-service internal design

user-service uses a conventional layered structure, which the other implemented services follow:

```
com.shopsphere.user
├── controller/   AuthController, UserController, AddressController, AdminUserController
├── service/      AuthService, UserService, AddressService, UserDetailsServiceImpl
├── repository/   UserRepository, RoleRepository, AddressRepository   (Spring Data JPA)
├── entity/       User, Role, UserAddress                              (JPA + Lombok)
├── dto/request/  RegisterRequest, LoginRequest, RefreshTokenRequest, UpdateProfileRequest,
│                 ChangePasswordRequest, AddressRequest, UpdateUserStatusRequest,
│                 UpdateUserRolesRequest, ValidationPatterns            (records + Bean Validation)
├── dto/response/ AuthResponse, UserResponse, AddressResponse, PageResponse
├── mapper/       UserMapper, AddressMapper                            (hand-written)
├── security/     SecurityConfig, JwtAuthenticationFilter, JwtService, UserPrincipal
├── exception/    GlobalExceptionHandler + 4 custom exceptions
├── config/       JwtProperties, AdminBootstrapProperties, DataInitializer
├── enums/        AddressType, RoleName, TokenType
└── UserServiceApplication
```

- **Controllers** are thin. They validate input (`@Valid`), take the current user from `@AuthenticationPrincipal UserPrincipal` and delegate to services.
- **Services** own the business rules and transactions (`@Transactional`), and they **return DTOs, never entities**. `spring.jpa.open-in-view` is `false`, so lazy relationships are only touched inside service transactions.
- **Repositories** use derived queries. `@EntityGraph(attributePaths = "roles")` loads roles together with a user, and `hibernate.default_batch_fetch_size: 50` batches lazy loads on paged lists.
- **Mappers** are plain `@Component` classes. MapStruct isn't used, so there's no extra annotation processor.
- **Errors** use RFC 9457 `ProblemDetail` JSON (`application/problem+json`) everywhere. That includes 401 and 403 responses produced by Spring Security, so clients see one consistent format.
- **Startup:** `DataInitializer` (an `ApplicationRunner`) seeds the three roles and optionally creates the first admin.

## 5b. product-service internal design

product-service uses the same layered structure, with **MongoDB** as its database. Products are naturally document-shaped: every product type has its own attributes, which a document can store without schema changes.

```
com.shopsphere.product
├── controller/   ProductController, CategoryController             (public, GET only)
│                 AdminProductController, AdminCategoryController   (/api/admin/**)
├── service/      ProductService, CategoryService, SlugGenerator
├── repository/   ProductRepository (+ ProductRepositoryCustom/Impl: dynamic search with MongoTemplate),
│                 CategoryRepository                                (Spring Data MongoDB)
├── entity/       Product, Category                                 (@Document + Lombok)
├── dto/request/  ProductRequest, ProductStatusRequest, CategoryRequest, ProductQueryParams, ProductSearchCriteria
├── dto/response/ ProductResponse, CategoryResponse, CategorySummary, PageResponse
├── mapper/       ProductMapper, CategoryMapper
├── security/     SecurityConfig, JwtAuthenticationFilter, JwtValidator, AuthenticatedUser
├── exception/    GlobalExceptionHandler, ResourceNotFoundException, ConflictException, BadRequestException
├── config/       JwtProperties, MongoConfig (auditing)
└── enums/        ProductStatus (DRAFT/ACTIVE/ARCHIVED), ProductSort
```

- **Search:** `ProductRepositoryCustomImpl` builds the MongoDB query from whichever filters are present: status, category set, brand, price range, tag and text.
  - Text search is a case-insensitive "contains" match on name, brand, description and tags.
  - User input is escaped with `Pattern.quote`, so it can never act as a regular expression.
  - The total for paging is only counted when it's needed (`PageableExecutionUtils`).
- **Category tree:** the category tree lives in a `parentId` field.
  - `CategoryService` loads all categories (a small collection) and builds trees, subtree id sets and cycle checks in memory.
  - A category filter matches the category **and all its subcategories**.
  - An inactive category hides its whole subtree from the public catalog.
- **Slugs:** generated from names (`SlugGenerator`), made unique with `-2`, `-3`, …, and **stable** when the name changes.
- **Prices:** `BigDecimal` stored as **Decimal128** (`@Field(targetType = DECIMAL128)`), so they're exact and range queries and sorting compare numerically.
- **Auditing:** `@EnableMongoAuditing` fills `createdAt`/`updatedAt` and `createdBy`/`updatedBy`. The `By` fields hold the user id from the JWT.
- **Optimistic locking:** `@Version` on both documents. A concurrent update returns 409 instead of silently overwriting.
- **Stock:** stock levels are **not** stored here; they belong to inventory-service.

## 5c. inventory-service internal design

inventory-service uses **MySQL**. Stock counting needs strict consistency: row locks, transactions and CHECK constraints are exactly what a relational database is good at.

```
com.shopsphere.inventory
├── controller/   InventoryController (public), AdminInventoryController, AdminReservationController,
│                 InternalReservationController (/internal, for order-service)
├── service/      InventoryService, ReservationService, ReservationExpiryScheduler (@Scheduled)
├── client/       ProductClient, ProductInfo           (REST call to product-service via Eureka)
├── repository/   InventoryItemRepository, StockReservationRepository, StockMovementRepository
├── entity/       InventoryItem, StockReservation, StockReservationItem, StockMovement
├── dto/          request: CreateInventoryRequest, RestockRequest, AdjustStockRequest, UpdateThresholdRequest, ReserveStockRequest
│                 response: InventoryResponse, AvailabilityResponse, ReservationResponse, StockMovementResponse, StockShortage, PageResponse
├── security/     SecurityConfig, JwtAuthenticationFilter, JwtValidator, AuthenticatedUser, CurrentUser
├── exception/    GlobalExceptionHandler + ResourceNotFound, Conflict, BadRequest, InsufficientStock, ServiceUnavailable
├── config/       InventoryProperties, JwtProperties, HttpClientConfig, SchedulingConfig
└── resources/db/migration/V1__create_inventory_schema.sql, V2__add_returned_status.sql   (Flyway)
```

- **Schema ownership:** the schema is owned by **Flyway** (`db/migration/V1__…sql`). Hibernate runs with `ddl-auto: validate`, so it checks that the entities match the tables but never changes them. This is the first service to use versioned migrations.
- **Stock rules live in the entity:** `InventoryItem` changes its quantities only through `reserve`, `release`, `commitReserved` and `changeOnHand`, which enforce `0 <= reserved <= onHand`. The database repeats these rules as CHECK constraints.
- **Concurrency:** reservations lock inventory rows with `SELECT … FOR UPDATE` (`@Lock(PESSIMISTIC_WRITE)`), **always in product-id order**.
  - The fixed order prevents deadlocks between overlapping reservations.
  - The locks make overselling impossible: a test with 20 parallel requests for 5 units gives exactly 5 reservations.
  - `@Version` protects admin edits as well.
- **Reservation lifecycle:** RESERVED → CONFIRMED (sold) / RELEASED (cancelled) / EXPIRED (timeout); CONFIRMED → RETURNED (order refunded before shipping; units back on hand).
  - Reserving is all-or-nothing and idempotent per order id, so order-service can safely retry.
  - `ReservationExpiryScheduler` releases expired reservations every 60 seconds, one transaction per reservation, re-checking each under lock.
- **Audit trail:** every stock change writes a `StockMovement` row in the same transaction, with the signed change, the after-state, a reason, the order id and the user id.
- **Service-to-service call:** creating inventory calls `GET http://product-service/api/admin/products/{id}`.
  - `product-service` is a **Eureka service name**, resolved by Spring Cloud LoadBalancer through a `@LoadBalanced RestClient.Builder`.
  - The caller's `Authorization` header is **relayed**, so product-service applies its own role checks to the same user.
  - Timeouts are 2 seconds to connect and 5 seconds to read.
  - Errors are translated: 404 becomes 400 ("product not found"), 401/403 becomes 403, and connection failures or 5xx become 503.
- **Lesson learned (the two builders):** `HttpClientConfig` defines **two** `RestClient.Builder` beans:
  - a plain `@Primary` one, for the Eureka client and everything else;
  - a `@LoadBalanced` one, for `ProductClient`.

  With only the load-balanced builder, the Eureka client used it, tried to resolve "localhost" as a service name, and the service **never registered**. The unit tests couldn't catch this because they disable Eureka; the end-to-end run did. `InventoryServiceApplicationTests` now guards against it.

## 5d. order-service internal design

order-service uses **PostgreSQL** (its own `order-db` container, separate from user-service's) with **Flyway** migrations and Hibernate `ddl-auto: validate`, like inventory-service. Endpoints are in [order-service.md](../api-documentation/order-service.md).

```
com.shopsphere.order
├── controller/   CartController, OrderController, AdminOrderController (/api/admin/orders),
│                 InternalOrderController (/internal/orders, for payment-service)
├── service/      CartService, CheckoutService, OrderService, OrderExpiryScheduler (@Scheduled)
├── client/       ProductClient, UserClient, InventoryClient, ServiceTokenProvider
│                 ProductSnapshot, AddressSnapshot, ReservationLine   (REST calls via Eureka)
├── repository/   CartRepository, OrderRepository
├── entity/       Cart, CartItem, CustomerOrder, OrderItem, OrderStatusChange, ShippingAddress (embedded)
├── dto/          request: SetCartItemRequest, CheckoutRequest, UpdateOrderStatusRequest, OrderPaymentRequest
│                 response: CartResponse, OrderResponse, OrderSummaryResponse, StockShortage, PageResponse
├── mapper/       OrderMapper
├── security/     SecurityConfig, JwtAuthenticationFilter, JwtValidator, AuthenticatedUser, CurrentUser
├── exception/    GlobalExceptionHandler, TraceIdProblemAdvice + ResourceNotFound, Conflict, BadRequest,
│                 InsufficientStock, ServiceUnavailable
├── config/       OrderProperties, JwtProperties, HttpClientConfig, SchedulingConfig, OpenApiConfig, ObservationConfig
├── enums/        OrderStatus
└── resources/db/migration/V1__create_order_schema.sql, V2__add_refunded_status.sql   (Flyway)
```

- **Cart:** one cart per user. Adding a product looks it up in product-service's public catalog (`GET /api/products/{id}`); only ACTIVE products are accepted, and the name, SKU and price are copied into the line as a snapshot. One currency per cart.
- **Checkout** (`CheckoutService`, one database transaction):
  1. Lock the cart row (`SELECT … FOR UPDATE`), so two parallel checkouts can't both use it.
  2. Read the shipping address from user-service (`GET /api/addresses/{id}`), **relaying the user's own token**, so user-service's ownership check applies.
  3. Re-read every product from product-service. It must still be ACTIVE, and the **current** price is used, not the cart's snapshot.
  4. Reserve all lines in inventory-service (`POST /internal/inventory/reservations`) with order-service's **service token**. A shortage gives 409 with the `unavailable` lines and keeps the cart.
  5. Save the order as PENDING with `expiresAt` = now + 14 minutes (inventory holds the stock for 15), write the first history row and empty the cart.
- **Compensation:** after reserving, `CheckoutService` registers a `TransactionSynchronization`. If the transaction rolls back after the stock was reserved, it releases the reservation in inventory-service. If that release fails too, inventory's own 15-minute expiry frees the stock.
- **Lifecycle:** PENDING → CONFIRMED (payment-service after a successful payment, or an admin as a manual override; inventory confirm, so the stock leaves on-hand), PENDING → CANCELLED (customer or admin; inventory release), CONFIRMED → SHIPPED → DELIVERED (admin), CONFIRMED → REFUNDED (payment-service refund; inventory return). Every status change locks the order row and writes an `order_status_history` row. Any other change gets 409.
- **Internal API:** `InternalOrderController` serves payment-service: `GET /internal/orders/{id}`, `POST …/payment-succeeded` and `POST …/refund`. Both POSTs are idempotent (repeating them on an already confirmed or refunded order is a no-op), and `JwtValidator` accepts only service tokens (signed with `SERVICE_JWT_SECRET`) on `/internal/**`.
- **Expiry:** `OrderExpiryScheduler` runs every 60 seconds, marks overdue PENDING orders EXPIRED and releases their reservations.
- **Order id:** the order's UUID is also the inventory reservation's `orderId`, so `GET /api/admin/inventory/reservations/{orderId}` shows the stock held for an order, and a retried reserve is idempotent.
- **HTTP clients:** all three clients use the `@LoadBalanced` `RestClient.Builder` (Eureka names `product-service`, `user-service`, `inventory-service`) with the JDK HTTP client, 2 seconds to connect and 5 seconds to read. As in inventory-service, a separate plain `@Primary` builder serves the Eureka client. An unreachable dependency, or a 5xx from it, gives **503**.
- **Ownership:** customers only see their own cart and orders; another user's order id gives 404.

## 5e. payment-service internal design

payment-service uses **PostgreSQL** (its own `payment-db` container) with **Flyway** migrations and Hibernate `ddl-auto: validate`. It charges a card for a PENDING order and tells order-service when the money is taken. The card processor is simulated (`FakePaymentProvider`), standing in for a real provider such as Stripe in test mode. Endpoints are in [payment-service.md](../api-documentation/payment-service.md).

```
com.shopsphere.payment
├── controller/   PaymentController (/api/payments), AdminPaymentController (/api/admin/payments)
├── service/      PaymentService, PaymentSettlement, FakePaymentProvider, PaymentReconciliationScheduler (@Scheduled)
├── client/       OrderClient, OrderSnapshot, ServiceTokenProvider   (REST calls to order-service /internal via Eureka)
├── repository/   PaymentRepository
├── entity/       Payment
├── dto/          request: CreatePaymentRequest, CardDetails, RefundRequest
│                 response: PaymentResponse, PageResponse
├── mapper/       PaymentMapper
├── security/     SecurityConfig, JwtAuthenticationFilter, JwtValidator, AuthenticatedUser, CurrentUser
├── exception/    GlobalExceptionHandler, TraceIdProblemAdvice + ResourceNotFound, Conflict, BadRequest, ServiceUnavailable
├── config/       PaymentProperties, JwtProperties, HttpClientConfig, SchedulingConfig, OpenApiConfig, ObservationConfig
├── enums/        PaymentStatus
└── resources/db/migration/V1__create_payment_schema.sql   (Flyway)
```

- **Paying** (`PaymentService.pay`, `POST /api/payments` with an `Idempotency-Key` header):
  1. If this user already used the key, return that payment (200), or 409 if it was for another order.
  2. Read the order from order-service (`GET /internal/orders/{id}`) with a **service token**. It must belong to the caller, be PENDING and not past `expiresAt`. The **amount always comes from order-service**, never from the request.
  3. Insert the payment as PROCESSING in its own short transaction. The unique indexes reject a second live payment for the order, or a parallel request with the same key.
  4. Charge the card **outside any database transaction**. A decline marks the payment FAILED; the order stays PENDING and can be paid again with a new key.
  5. On success, mark it SUCCEEDED, then `PaymentSettlement.confirmOrder` locks the payment row and calls `POST /internal/orders/{id}/payment-succeeded`. order-service confirms the order and the stock in inventory-service.
- **Why the charge is outside a transaction:** a provider call can take seconds. Holding a database connection and row locks that long would limit throughput, and a rollback can't undo money that has already moved. Instead every state change (PROCESSING → SUCCEEDED/FAILED → order confirmed) is its own short transaction, and the PROCESSING row recorded before the charge means a crash mid-charge is never invisible.
- **Idempotency:** the key is unique per user (`UNIQUE (user_id, idempotency_key)`), so a client can safely retry after a timeout without being charged twice. Separately, a partial unique index allows at most one PROCESSING, SUCCEEDED or REFUNDED payment per order, so even two requests with different keys can't both charge.
- **Compensation (automatic refund):** if order-service answers 409 to `payment-succeeded` (the order expired or was cancelled while the card was charged), the money is refunded at once and the payment becomes REFUNDED with `refundedBy` = `system`.
- **Reconciliation:** if order-service is unreachable after the charge, the payment stays SUCCEEDED with `orderConfirmed = false`. `PaymentReconciliationScheduler` runs every 60 seconds (`payment.reconciliation.*`), retries the confirmation for those payments, and marks payments stuck in PROCESSING for more than 10 minutes (`payment.processing-timeout`) as FAILED ("Payment timed out"). `payment-succeeded` is idempotent in order-service, so retries are safe.
- **Admin refund:** only SUCCEEDED payments. order-service is called first (`POST /internal/orders/{id}/refund`: CONFIRMED → REFUNDED, inventory returns the stock); if the order has shipped it answers 409 and nothing is refunded. Then the money is refunded. Repeating the refund is a no-op.
- **Card data:** only the brand and last four digits are stored. The number and CVC exist only in the request object, whose `toString` hides them, so they never reach logs or the database.
- **HTTP client:** `OrderClient` uses the `@LoadBalanced` `RestClient.Builder` (`ORDER_SERVICE_URL`, default `http://order-service`), with a separate plain `@Primary` builder for the Eureka client, as in the other services. Before the charge, an unreachable order-service gives **503** and nothing is charged.

### Service-to-service calls

| Caller | Callee | Call | Credentials |
|---|---|---|---|
| inventory-service | product-service | `GET /api/admin/products/{id}` (when inventory is created) | the admin's token, relayed |
| order-service | product-service | `GET /api/products/{id}` (cart and checkout) | none (public catalog) |
| order-service | user-service | `GET /api/addresses/{id}` (checkout) | the customer's token, relayed |
| order-service | inventory-service | `POST /internal/inventory/reservations`, `…/{orderId}/confirm`, `…/{orderId}/release`, `…/{orderId}/return` | service token (`ROLE_SERVICE`, `SERVICE_JWT_SECRET`); see [security](security.md#service-to-service-tokens) |
| payment-service | order-service | `GET /internal/orders/{id}`, `POST …/{id}/payment-succeeded`, `POST …/{id}/refund` | service token (subject `payment-service`) |

All calls go through Eureka and Spring Cloud LoadBalancer, never through the gateway, and appear in the same trace as the request that caused them. A payment's trace spans api-gateway → payment-service → order-service → inventory-service.

## 5f. Domain events (transactional outbox)

user-, order- and payment-service tell the rest of the system what happened by publishing **domain events** to RabbitMQ. They don't publish directly from the request: a database commit and a broker publish can't be one atomic step, so a crash between them would either lose the event or announce a change that was rolled back. Instead each service has an `outbox` package:

```
com.shopsphere.<service>.outbox
├── OutboxEvent        entity for the outbox_events table (type, routing key, aggregate id, JSON payload, traceparent, published_at, attempts, last_error)
├── OutboxRepository   pending rows, oldest first, SELECT … FOR UPDATE SKIP LOCKED; deletes old published rows
├── OutboxService      record(...) with propagation MANDATORY: must run inside the caller's business transaction
├── OutboxPublisher    @Scheduled every second: publishes up to 50 rows per transaction and waits for the broker's confirm
└── OutboxConfig       declares the topic exchange shopsphere.events and its alternate exchange shopsphere.events.unrouted
```

- **Atomic with the change:** `OrderEvents`, `PaymentEvents` and `AuthService.register` call `OutboxService.record` inside the same `@Transactional` method that changes the order, payment or user. Either both commit or neither does.
- **Publishing:** `OutboxPublisher` locks pending rows with `SKIP LOCKED`, so several instances of a service can run without sending a row twice in parallel. Each message is persistent, has `message_id` = event id, and is marked published only after RabbitMQ's **publisher confirm** (5-second timeout). On a broker error the row records the error and the batch stops, keeping the order; the next run retries. Published rows are deleted after 7 days.
- **Delivery guarantee:** at least once. Consumers must deduplicate by `eventId` (notification-service does, with a unique column).
- **Unroutable events:** `shopsphere.events` has an alternate exchange, so an event no queue is bound for lands in the `shopsphere.events.unrouted` queue instead of being dropped.
- **Tracing:** the outbox stores the W3C `traceparent` of the request that recorded the event, and the publisher's span (`outbox publish <EventType>`) continues that trace, so the consumer's work joins the original request's trace.
- **Schema:** Flyway `V3__create_outbox.sql` in order-service, `V2__create_outbox_and_user_email.sql` in payment-service (which also adds `payments.user_email`), and Hibernate `ddl-auto: update` in user-service.
- **Health:** the publishers turn off Spring Boot's RabbitMQ health indicator: events wait safely in the outbox while the broker is down, so that shouldn't mark the service unhealthy.

The events and their payloads are listed in [notification-service.md](../api-documentation/notification-service.md#event-catalog).

## 5g. notification-service internal design

notification-service uses **PostgreSQL** (its own `notification-db` container, host port 5435) with **Flyway** and Hibernate `ddl-auto: validate`. It is the only consumer of the event bus so far. Endpoints and the event catalog are in [notification-service.md](../api-documentation/notification-service.md).

```
com.shopsphere.notification
├── messaging/    NotificationListener (@RabbitListener on notification.events), EventEnvelope
├── service/      NotificationProcessor (idempotency + outcome), EmailComposer (templates), EmailSender (SMTP, traced),
│                 NotificationService (read side)
├── controller/   NotificationController (/api/notifications), AdminNotificationController (/api/admin/notifications)
├── repository/   NotificationRepository
├── entity/       Notification
├── dto/response/ NotificationResponse, PageResponse
├── mapper/       NotificationMapper
├── security/     SecurityConfig, JwtAuthenticationFilter, JwtValidator, AuthenticatedUser, CurrentUser
├── exception/    GlobalExceptionHandler, TraceIdProblemAdvice + ResourceNotFound, Conflict, BadRequest, ServiceUnavailable
├── config/       RabbitTopology, NotificationProperties, JwtProperties, OpenApiConfig, ObservationConfig
├── enums/        NotificationStatus
└── resources/db/migration/V1__create_notification_schema.sql   (Flyway)
```

- **Topology** (`RabbitTopology`): queue `notification.events` bound to `shopsphere.events` with `order.#`, `payment.#` and `user.#`; its dead-letter target is `notification.events.retry`, a queue with a message TTL of `notification.retry-delay` (10 s) whose own dead-letter target is the main queue again. `notification.events.dlq` holds messages that are given up.
- **Processing:** `NotificationProcessor.process` runs in one transaction: look up the event id; if it's already SENT or SKIPPED, do nothing; otherwise render the email, send it and save the row as SENT (or SKIPPED without a template or address). A send failure throws, the transaction rolls back and the listener rejects the message, so RabbitMQ parks it in the retry queue.
- **Retry count:** read from RabbitMQ's `x-death` header (rejections from `notification.events`). After the first attempt and `notification.max-retries` (3) retries, the listener copies the message to the DLQ with `x-failure-reason`, stores a FAILED row and acknowledges it. Unparseable messages go to the DLQ at once.
- **Security:** same pattern as payment-service: stateless JWT validation with `JWT_SECRET`, identity from the token's claims, `/api/admin/**` for ADMIN or MANAGER, customers see only rows whose `user_id` is their own (404 otherwise).
- **Tracing:** listener and `RabbitTemplate` observations are enabled, and `EmailSender` wraps the SMTP call in an observation named `send email <EventType>`.

## 6. Build structure (Maven)

- **Independent modules:** every module is a standalone Spring Boot project whose parent is `spring-boot-starter-parent:4.0.8`, so any module builds on its own (`./mvnw -f services/user-service/pom.xml package`).
- **Spring Cloud BOM:** all 9 modules import `spring-cloud-dependencies:2025.1.3` in their own `dependencyManagement`. The business services need it for the Eureka and Config clients.
- **Root aggregator:** the root `pom.xml` is an **aggregator only** (`<packaging>pom</packaging>` plus `<modules>`), not a parent. `./mvnw clean package` at the root builds everything.
- **Maven Wrapper:** pinned to Maven 3.9.16 (`mvnw`, `mvnw.cmd`, `.mvn/wrapper/`), so Maven doesn't need to be installed.
- **Java version:** bytecode targets Java 21 (`java.version=21`). The build machine runs JDK 27, which compiles for 21.

### Technology versions

| Technology | Version | Where |
|---|---|---|
| Java (target) | 21 | all modules |
| Spring Boot | 4.0.8 | all modules |
| Spring Cloud | 2025.1.3 | all modules |
| Spring Security | 7.0.x (managed by Boot) | user, product, inventory, order, payment and notification services |
| Spring Cloud Gateway | `spring-cloud-starter-gateway-server-webflux` | api-gateway |
| Hibernate / Spring Data JPA | managed by Boot | user-service, inventory-service, order-service, payment-service, notification-service |
| Spring Data MongoDB / MongoDB Java driver | managed by Boot (driver 5.6) | product-service |
| jjwt | 0.13.0 | user, product, inventory, order, payment and notification services, api-gateway |
| Lombok | 1.18.48 (overrides Boot's 1.18.46, which fails on the JDK 27 compiler) | user-service, product-service |
| Testcontainers | 2.0.5 (managed by Boot) | product-service tests (`mongo:8.0`), inventory-service tests (`mysql:8.4`), order-, payment- and notification-service tests (`postgres:17-alpine`), order-service outbox and notification-service flow tests (`rabbitmq:4.1-management-alpine`) |
| MongoDB image | `mongo:8.0` | Docker |
| MySQL Connector/J | 9.7.0 (managed by Boot) | inventory-service |
| Flyway | 11.14.1 (managed by Boot, with `flyway-mysql` / `flyway-database-postgresql`) | inventory-service, order-service, payment-service, notification-service |
| MySQL image | `mysql:8.4` | Docker |
| Spring Cloud LoadBalancer + RestClient | managed by Spring Cloud / Boot | inventory-service → product-service; order-service → product-, user- and inventory-service; payment-service → order-service |
| PostgreSQL driver | managed by Boot | user-service, order-service, payment-service, notification-service (runtime) |
| H2 | managed by Boot | user-service (tests only) |
| PostgreSQL image | `postgres:17-alpine` | Docker |
| Runtime image | `eclipse-temurin:21-jre` | all Dockerfiles |
| Maven | 3.9.16 (wrapper) | build |
| springdoc-openapi | 3.0.3 | all six business services (webmvc-ui), api-gateway (webflux-ui) |
| Spring AMQP (`spring-boot-starter-amqp`) | managed by Boot | user-, order- and payment-service (outbox publishers), notification-service (consumer) |
| Spring Mail (`spring-boot-starter-mail`) | managed by Boot | notification-service |
| RabbitMQ image | `rabbitmq:4.1-management` | Docker (event bus) |
| Mailpit image | `axllent/mailpit:latest` | Docker (development SMTP server) |
| Micrometer Tracing + OpenTelemetry | `spring-boot-starter-opentelemetry` (managed by Boot) | api-gateway and all 6 services |
| Redis image | `redis:8.0` | Docker (gateway rate limiting) |
| Grafana LGTM image | `grafana/otel-lgtm:0.42.0` | Docker (observability) |
| Grafana Alloy image | `grafana/alloy:v1.22.1` | Docker (log shipping) |

## 7. Containers (Docker)

- **Images:** each module has a minimal `Dockerfile` (`eclipse-temurin:21-jre`, copies `target/*.jar`, runs `java -jar`). Jars must be built first with `./mvnw clean package -DskipTests`.
- **`docker/docker-compose.yml`:** defines 20 containers: `user-db` (PostgreSQL), `product-db` (MongoDB, with a root user from `.env`), `inventory-db` (MySQL, with an app user from `.env` and a random root password), `order-db` (PostgreSQL, host port 5433), `payment-db` (PostgreSQL, host port 5434), `notification-db` (PostgreSQL, host port 5435), `rabbitmq` (event bus, user from `.env`, management UI on 15672), `mailpit` (fake SMTP server, inbox UI on 8025), `redis` (gateway rate limits, password from `.env`, nothing persisted), `eureka-server`, `config-server`, `api-gateway`, the 6 services, and for observability `lgtm` (Grafana, Tempo, Loki, Prometheus, OpenTelemetry collector) and `alloy` (log shipper). See [observability.md](observability.md).
- **Shared settings:** YAML anchors give every Spring Cloud client its common environment: `x-logging-env` (JSON logs), `x-cloud-env` (`EUREKA_URL`, `CONFIG_SERVER_URL`, `OTLP_ENDPOINT` pointing at the container names) and `x-rabbit-env` (`RABBITMQ_HOST`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, for user-, order-, payment- and notification-service).
- **Startup order:**
  - `user-service` waits for `user-db` to be **healthy** (`pg_isready` healthcheck), `product-service` waits for `product-db` (`mongosh` ping), `inventory-service` waits for `inventory-db` (`mysqladmin ping`), `order-service` waits for `order-db` (`pg_isready`), `payment-service` waits for `payment-db` (`pg_isready`), and `notification-service` waits for `notification-db` (`pg_isready`). user-, order-, payment- and notification-service also wait for `rabbitmq` to be healthy (`rabbitmq-diagnostics ping`).
  - The other `depends_on` entries only order startup; they don't wait for readiness.
  - The optional config import and Eureka's retry make that tolerable.
- **Secrets:** they come from `docker/.env` (git-ignored; template in `docker/.env.example`): `USER_DB_USERNAME`, `USER_DB_PASSWORD`, `PRODUCT_DB_USERNAME`, `PRODUCT_DB_PASSWORD`, `INVENTORY_DB_USERNAME`, `INVENTORY_DB_PASSWORD`, `ORDER_DB_USERNAME`, `ORDER_DB_PASSWORD`, `PAYMENT_DB_USERNAME`, `PAYMENT_DB_PASSWORD`, `NOTIFICATION_DB_USERNAME`, `NOTIFICATION_DB_PASSWORD`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `REDIS_PASSWORD`, `JWT_SECRET`, `SERVICE_JWT_SECRET` (only order-, inventory- and payment-service get it), `ADMIN_EMAIL`, `ADMIN_PASSWORD`. Compose refuses to start if a required one is missing (`${VAR:?message}`).
- **Data:** database data persists in the named volumes `user-db-data`, `product-db-data`, `inventory-db-data`, `order-db-data`, `payment-db-data` and `notification-db-data`; RabbitMQ's queues persist in `rabbitmq-data`.
- **Ports:** all service ports are published to the host for development convenience. See the security notes on why production should expose only 8080.

## 8. Design decisions

| Decision | Why |
|---|---|
| Independent Maven modules plus an aggregator, instead of a shared parent POM | Each service can be built, versioned and containerized on its own, as microservices should be |
| Gateway routes by service name (`lb://`) | No hard-coded hosts; supports multiple instances and Docker networking |
| Optional Config Server import | A Config Server outage doesn't stop services starting |
| JWT validated at the gateway **and** in user-service | The gateway gives one front door; the service doesn't blindly trust the network and can check live account state (disabled or deleted) |
| `X-User-*` headers forwarded by the gateway | Future services can read the caller's identity without parsing JWTs; the gateway strips client-sent copies so they can't be forged through it |
| DTOs as Java records, hand-written mappers | Explicit and dependency-free; entities never leak out of the service layer |
| `ProblemDetail` (RFC 9457) for all errors | Standard, consistent error JSON across the service and the gateway |
| `ddl-auto: update` for now | Fast iteration during early development; to be replaced by Flyway/Liquibase migrations |

## 9. Current limitations

- **Business services:** all six are implemented. The card processor in payment-service is simulated (`FakePaymentProvider`); a real provider would add webhooks for asynchronous results. Service-to-service calls are synchronous REST (inventory → product; order → user, product, inventory; payment → order). Checkout keeps its database transaction and the cart row lock open during those remote calls, which is fine at this scale but limits throughput per cart. Apart from the checkout compensation, the reservation and order expiry, and payment-service's automatic refund and reconciliation job, nothing keeps data consistent *across* services yet: deleting a product leaves its inventory record behind, which is harmless because it's just a stock count, but archiving products is preferred. Domain events exist now (user, order and payment, via the outbox), but only notification-service consumes them; product-service publishes none yet.
- **Events:** emails are plain text and only go out by email (no SMS or push). The dead-letter queue has no consumer or replay tool; messages are inspected and re-published by hand in the RabbitMQ UI. Event payloads have no schema version yet.
- **No circuit breaker or retry on service calls:** inventory-, order- and payment-service have timeouts, but no Resilience4j circuit breakers or retries (payment-service's reconciliation job is the only retry).
- **Product search:** the "contains" text search can't use an index, which is fine for a catalog of thousands of products. At large scale, move to a MongoDB text or Atlas Search index, or a search engine.
- **Resilience:** the gateway rate-limits every route (Redis), but there are no circuit breakers or retries yet.
- **CORS:** no CORS configuration, which a browser frontend on another origin will need.
- **Config Server:** uses the local filesystem, not a Git repository, so there's no versioned config history or refresh mechanism (`/actuator/refresh`, Spring Cloud Bus).
- **Database schema:** user-service's tables are still created by Hibernate (`ddl-auto: update`); inventory-, order- and payment-service use versioned Flyway migrations.
- **Observability:** tracing, central logging and metrics are in place ([observability.md](observability.md)), but database queries are not yet traced as their own spans and there are no alert rules.
- **Security:** see the limitations section in [security.md](security.md).
