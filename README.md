# ShopSphere

ShopSphere is an e-commerce backend built with **Spring Boot** and **Spring Cloud** using a **microservices architecture**. Each business area (users, products, orders, inventory, payments and notifications) is its own Spring Boot application. Shared infrastructure services handle service discovery, centralized configuration and API routing.

> **Detailed documentation:** [docs/README.md](docs/README.md) covers architecture, security, database design, APIs and the development guide.

> **Status:** Infrastructure (Eureka, Config Server, a JWT-secured API Gateway) **user-service** (authentication, profile, addresses, user administration) **product-service** (public catalog with search, product and category management), **inventory-service** (stock levels, order reservations, stock history), **order-service** (cart, checkout with stock reservation, order lifecycle) and **payment-service** (idempotent card payments with a simulated provider, order confirmation, refunds) and **notification-service** (emails for user, order and payment events from RabbitMQ, with retries and a dead-letter queue) are implemented. user-, order- and payment-service publish their domain events through a **transactional outbox**. See [Development Status](#development-status).

---

## Technology Stack

| Area | Technology |
|---|---|
| Language | Java 21 (bytecode target; builds on any JDK 21+) |
| Framework | Spring Boot 4.0.8 |
| Cloud | Spring Cloud 2025.1.3 |
| Build | Maven 3.9 (Maven Wrapper included) |
| Service discovery | Spring Cloud Netflix Eureka Server |
| Configuration | Spring Cloud Config Server (native / filesystem backend) |
| Edge / routing | Spring Cloud Gateway (WebFlux) |
| Monitoring | Spring Boot Actuator |
| Containers | Docker, Docker Compose |
| Persistence | Spring Data JPA / Hibernate, Lombok |
| Databases | PostgreSQL (user-service), MongoDB (product-service), MySQL + Flyway (inventory-service), PostgreSQL + Flyway (order-, payment- and notification-service) |
| Messaging | RabbitMQ 4.1 (Spring AMQP), transactional outbox in the publishing services |
| Email | Spring Mail over SMTP; Mailpit catches all emails in development |

---

## Architecture Overview

```text
                        ┌──────────────────────┐
     Clients  ────────► │  API Gateway  :8080  │
                        └──────────┬───────────┘
                                   │  lb://<service> via Eureka
        ┌──────────────┬───────────┼────────────┬───────────────┬──────────────────┐
        ▼              ▼           ▼            ▼               ▼                  ▼
  user-service  product-service order-service inventory-service payment-service notification-service
     :8081          :8082          :8083         :8084            :8085             :8086

  ┌───────────────────────┐        ┌──────────────────────────┐
  │ Eureka Server  :8761  │        │ Config Server  :8888     │──► config-repo/
  │ (service registry)    │        │ (centralized config)     │
  └───────────────────────┘        └──────────────────────────┘

  user / order / payment ──(outbox)──► RabbitMQ exchange shopsphere.events ──► notification-service ──► SMTP (Mailpit :8025)
```

- **API Gateway** will be the single entry point for clients and will route requests to the business services.
- **Eureka Server** is the service registry. Services will register with it so they can find each other.
- **Config Server** serves the centralized configuration in `config-repo/`.
- **Business services** each own their own data and can be built, deployed and scaled independently.
- **RabbitMQ** carries domain events (`UserRegistered`, `OrderPlaced`, `PaymentSucceeded`, …). Each publisher writes them to an `outbox_events` table in the same transaction as the change and sends them with publisher confirms; notification-service consumes them and sends emails. See [docs/api-documentation/notification-service.md](docs/api-documentation/notification-service.md).

The API Gateway and every business service register with Eureka and load configuration from the Config Server at startup. The Config Server import is `optional:`, so a service still starts if the Config Server is down. The gateway routes requests by service name (`lb://user-service`, ...), so it finds instances through Eureka and load-balances between them.

| Gateway path (`http://localhost:8080`) | Routed to |
|---|---|
| `/api/auth/**`, `/api/users/**`, `/api/addresses/**`, `/api/admin/users/**` | user-service |
| `/api/products/**`, `/api/categories/**` (public GET), `/api/admin/products/**`, `/api/admin/categories/**` | product-service |
| `/api/orders/**`, `/api/cart/**`, `/api/admin/orders/**` | order-service (`/internal/**` is not routed) |
| `/api/inventory/**` (public GET), `/api/admin/inventory/**` | inventory-service (`/internal/**` is not routed) |
| `/api/payments/**`, `/api/admin/payments/**` | payment-service |
| `/api/notifications/**`, `/api/admin/notifications/**` | notification-service |

Each client reads `EUREKA_URL` (default `http://localhost:8761/eureka/`) and `CONFIG_SERVER_URL` (default `http://localhost:8888`). Docker Compose sets both.

---

## Microservices

| Service | Package | Responsibility |
|---|---|---|
| user-service | `com.shopsphere.user` | User accounts, profiles, authentication |
| product-service | `com.shopsphere.product` | Product catalog |
| order-service | `com.shopsphere.order` | Shopping cart, checkout, order lifecycle |
| inventory-service | `com.shopsphere.inventory` | Stock levels and reservations |
| payment-service | `com.shopsphere.payment` | Payments for orders (simulated card provider), refunds |
| notification-service | `com.shopsphere.notification` | Email notifications from domain events (RabbitMQ), notification log |

Every business service uses the same package layout (plus `security/`, `client/`, `outbox/` or `messaging/` where needed):

```text
com/shopsphere/<service>/
├── controller/
├── service/
├── repository/
├── entity/
├── dto/
├── mapper/
├── exception/
├── config/
└── <Service>Application.java
```

## Infrastructure Services

| Service | Package | Description |
|---|---|---|
| eureka-server | `com.shopsphere.eureka` | Netflix Eureka registry (`@EnableEurekaServer`). Dashboard at http://localhost:8761 |
| config-server | `com.shopsphere.config` | Config Server (`@EnableConfigServer`) using the `native` profile to serve `config-repo/` |
| api-gateway | `com.shopsphere.gateway` | Spring Cloud Gateway (reactive). Routes `/api/**` to the business services through Eureka. |

---

## Project Structure

```text
shopsphere/
├── infrastructure/
│   ├── eureka-server/
│   ├── config-server/
│   └── api-gateway/
├── services/
│   ├── user-service/
│   ├── product-service/
│   ├── order-service/
│   ├── inventory-service/
│   ├── payment-service/
│   └── notification-service/
├── config-repo/                 # Centralized config served by config-server
│   ├── application.yml          # Shared by all services
│   └── <service-name>.yml       # One file per business service
├── docker/
│   └── docker-compose.yml
├── docs/
│   ├── architecture/
│   ├── api-documentation/
│   └── database-design/
├── .mvn/wrapper/                # Maven Wrapper configuration
├── mvnw, mvnw.cmd               # Maven Wrapper scripts
├── pom.xml                      # Build aggregator (not a parent POM)
├── .gitignore
└── README.md
```

Each module looks like this:

```text
<module>/
├── src/main/java/com/shopsphere/<name>/...
├── src/main/resources/application.yml
├── src/test/java/com/shopsphere/<name>/<Name>ApplicationTests.java
├── Dockerfile
└── pom.xml
```

### Maven layout

- Every module is a **standalone Spring Boot project** whose parent is `spring-boot-starter-parent`. You can build any module on its own.
- Infrastructure modules import the `spring-cloud-dependencies` BOM in their own `pom.xml`.
- The root `pom.xml` only aggregates the modules, so one command builds everything. It is not a parent POM and adds no configuration.

---

## Port Allocation

| Application | Port |
|---|---:|
| API Gateway | 8080 |
| User Service | 8081 |
| Product Service | 8082 |
| Order Service | 8083 |
| Inventory Service | 8084 |
| Payment Service | 8085 |
| Notification Service | 8086 |
| Eureka Server | 8761 |
| Config Server | 8888 |
| RabbitMQ (AMQP / management UI) | 5672 / 15672 |
| Mailpit (web UI / SMTP) | 8025 / 1025 |

---

## Getting Started

### Prerequisites

- JDK 21 or newer
- Docker (optional, for containers)

You don't need to install Maven. Use the included wrapper: `./mvnw` on macOS/Linux/Git Bash, or `mvnw.cmd` on Windows.

### Build everything

```bash
./mvnw clean package
```

### Build a single module

```bash
./mvnw -f services/user-service/pom.xml clean package
```

### Run an individual application

Option 1: Spring Boot Maven plugin (from the project root):

```bash
./mvnw -f infrastructure/eureka-server/pom.xml spring-boot:run
./mvnw -f infrastructure/config-server/pom.xml spring-boot:run
./mvnw -f infrastructure/api-gateway/pom.xml spring-boot:run
./mvnw -f services/user-service/pom.xml spring-boot:run
# ...same pattern for the other services
```

Option 2: run the packaged jar from the module directory:

```bash
cd services/user-service
java -jar target/user-service-0.0.1-SNAPSHOT.jar
```

Option 3: run the `*Application` main class from your IDE.

> **product-service needs MongoDB** (`cd docker && docker compose up -d product-db`), `JWT_SECRET`, and `MONGODB_URI` with credentials. **inventory-service needs MySQL** (`docker compose up -d inventory-db`), `JWT_SECRET`, `SERVICE_JWT_SECRET`, `DB_USERNAME`/`DB_PASSWORD`, and a running product-service. **order-service needs PostgreSQL** (`docker compose up -d order-db`, host port 5433), `JWT_SECRET`, `SERVICE_JWT_SECRET` (same value as inventory-service), `DB_USERNAME`/`DB_PASSWORD`, and running user-, product- and inventory-services for checkout. **payment-service needs PostgreSQL** (`docker compose up -d payment-db`, host port 5434), `JWT_SECRET`, `SERVICE_JWT_SECRET`, `DB_USERNAME`/`DB_PASSWORD`, and a running order-service. user-, order- and payment-service publish events to **RabbitMQ** (`docker compose up -d rabbitmq`, `RABBITMQ_USERNAME`/`RABBITMQ_PASSWORD`); without it they keep working and the events wait in their outbox. **notification-service needs PostgreSQL** (`docker compose up -d notification-db`, host port 5435), RabbitMQ, an SMTP server (`docker compose up -d mailpit`), `JWT_SECRET` and `DB_USERNAME`/`DB_PASSWORD`. See [docs/development-guide.md](docs/development-guide.md).

> **user-service needs PostgreSQL.** Start a database (for example, just the `user-db` container: `cd docker && docker compose up -d user-db`) and set these environment variables before running user-service:
>
> | Variable | Default | Notes |
> |---|---|---|
> | `DB_URL` | `jdbc:postgresql://localhost:5432/shopsphere_users` | |
> | `DB_USERNAME` | none, required | Same value as `USER_DB_USERNAME` in `docker/.env` |
> | `DB_PASSWORD` | none, required | Same value as `USER_DB_PASSWORD` in `docker/.env` |
> | `JWT_SECRET` | none, required | Base64 key, at least 256 bits (`openssl rand -base64 48`). **The API Gateway, product-service, inventory-service, order-service, payment-service and notification-service need the same value.** |
> | `ADMIN_EMAIL`, `ADMIN_PASSWORD` | empty | Optional. Creates the first admin account at startup. |
>
> Hibernate creates or updates the tables on startup (`ddl-auto: update`). Tests use an in-memory H2 database, so `./mvnw package` works without PostgreSQL.

> **Config Server note:** By default it reads `file:../../config-repo/`, relative to its working directory (`infrastructure/config-server/`). Options 1 and 2 use that directory. If you start it from somewhere else, set `CONFIG_REPO_LOCATION`, for example `CONFIG_REPO_LOCATION=file:/absolute/path/to/config-repo/`.

**Recommended startup order:** Eureka Server → Config Server → business services → API Gateway. After a service starts, the gateway can take up to about 30 seconds to see it in Eureka. Until then, requests to that service return 503.

### Run with Docker Compose

```bash
./mvnw clean package -DskipTests     # build the jars that the Dockerfiles copy
cd docker
cp .env.example .env                 # then set the database and RabbitMQ credentials, JWT_SECRET and SERVICE_JWT_SECRET in .env
docker compose up --build
```

Emails sent by notification-service show up in Mailpit at **http://localhost:8025**; the RabbitMQ management UI is at **http://localhost:15672** (credentials from `docker/.env`).

---

## Observability (tracing, logs, metrics)

Open **http://localhost:3000** (Grafana) with the stack running.
- **Tracing:** OpenTelemetry traces follow each request from the gateway through every service (Tempo), including the events it causes: outbox → RabbitMQ → notification-service → email.
- **Logs:** all container logs are collected as JSON by Grafana Alloy (Loki), and you can click from a log line to its trace.
- **Trace id for clients:** every response has an `X-Trace-Id` header, and error bodies include `traceId`.

Details are in [docs/architecture/observability.md](docs/architecture/observability.md).

## API Documentation (Swagger UI)

With the stack running, open **http://localhost:8080/swagger-ui.html**. It's one page for all six business services, with a dropdown to switch between them. See [docs/api-documentation](docs/api-documentation/README.md) for per-service URLs and how to authorize.

## Security

ShopSphere uses stateless JWT authentication.

1. **Getting tokens:** a client registers or logs in at `POST /api/auth/register` or `/api/auth/login`, through the gateway. user-service checks the credentials (BCrypt-hashed passwords, Spring Security) and returns a short-lived **access token** (15 min) and a **refresh token** (7 days). Both are HMAC-signed with `JWT_SECRET`.
2. **Calling the API:** the client sends `Authorization: Bearer <accessToken>` on every other request.
3. **Gateway check:** the **API Gateway** validates the token's signature, expiry, issuer and type before routing anything except login, register and refresh.
   - A missing or invalid token gets `401`.
   - `/api/admin/**` also requires `ROLE_ADMIN` or `ROLE_MANAGER`; otherwise the request gets `403`.
   - The gateway adds `X-User-Id`, `X-User-Email` and `X-User-Roles` headers for downstream services, after removing any copies a client tried to send.
4. **Service check:** **user-service validates the token again** and re-loads the user, so a disabled or deleted user is rejected immediately. Admin actions are also protected with `@PreAuthorize`. product-, inventory-, order-, payment- and notification-service validate the token again too.
5. **Expired access tokens:** the client calls `POST /api/auth/refresh` with the refresh token to get a new pair.
6. **Service-to-service calls:** order-service calls inventory-service's `/internal` reservation API, and payment-service calls order-service's `/internal` order API, each with its own short-lived **service token**, signed with a separate secret, `SERVICE_JWT_SECRET`. User tokens are refused there. Details in [security](docs/architecture/security.md#service-to-service-tokens).
7. **Rate limiting:** the gateway limits every route using Redis: 5 login/register/refresh requests per minute per IP, and 20 requests per second (bursts of 40) per user elsewhere. Over the limit gets `429`. Details in [security §4.1](docs/architecture/security.md#41-rate-limiting).

`JWT_SECRET` and `SERVICE_JWT_SECRET` are never stored in the repository. Set the same `JWT_SECRET` for user-service, the API Gateway and the other implemented services. Endpoint details are in [docs/api-documentation/user-service.md](docs/api-documentation/user-service.md).

> **Service ports are directly reachable during development.** In production, expose only the gateway (port 8080). Services should then trust the `X-User-*` headers only on a private network.

---

## Health Endpoints

Every application exposes the standard Spring Boot Actuator health endpoint:

| Application | Health URL |
|---|---|
| API Gateway | http://localhost:8080/actuator/health |
| User Service | http://localhost:8081/actuator/health |
| Product Service | http://localhost:8082/actuator/health |
| Order Service | http://localhost:8083/actuator/health |
| Inventory Service | http://localhost:8084/actuator/health |
| Payment Service | http://localhost:8085/actuator/health |
| Notification Service | http://localhost:8086/actuator/health |
| Eureka Server | http://localhost:8761/actuator/health |
| Config Server | http://localhost:8888/actuator/health |

Expected response (HTTP 200):

```json
{"groups":["liveness","readiness"],"status":"UP"}
```

---

## Development Status

### Phase 0: Project foundation (done)

- [x] Monorepo structure with 6 business services and 3 infrastructure services
- [x] Independent Maven build for every module, plus a root aggregator and Maven Wrapper
- [x] Eureka Server, Config Server (native backend) and API Gateway set up
- [x] Unique application name and port for each service
- [x] Actuator health endpoint on every application
- [x] Initial Dockerfiles and Docker Compose file

### Upcoming phases

- [x] Register the gateway and services with Eureka (Eureka clients)
- [x] Make the gateway and services Config Server clients
- [x] Add API Gateway routes (load-balanced through Eureka)
- [x] user-service: PostgreSQL + JPA entities (`users`, `roles`, `user_roles`, `user_addresses`)
- [x] product-service: MongoDB catalog (products, category tree), public search API, admin management, JWT security
- [x] inventory-service: MySQL + Flyway, stock management with history, order reservations (all-or-nothing, idempotent, no overselling, auto-expiry), first service-to-service call (→ product-service via Eureka)
- [x] order-service: PostgreSQL + Flyway, cart, checkout (prices from product-service, address from user-service, stock reserved in inventory-service with compensation), order lifecycle and expiry, service tokens for `/internal` calls
- [x] payment-service: PostgreSQL + Flyway, idempotent payments (simulated card provider), at most one live payment per order, order confirmation through order-service, automatic refund and reconciliation job, admin refunds with stock returned
- [x] notification-service: PostgreSQL + Flyway, emails for user, order and payment events (RabbitMQ consumer, idempotent, retry and dead-letter queues), notification log API
- [x] user-service: registration, login, JWT access/refresh tokens, profile, addresses, user administration
- [x] Authentication and authorization (Spring Security + JWT), enforced at the API Gateway and in user-service
- [x] Inter-service communication over REST (through Eureka)
- [x] Messaging: RabbitMQ with a transactional outbox in user-, order- and payment-service
- [ ] Caching (Redis)
- [x] API documentation (Swagger UI) and observability (tracing, central logging, metrics)
- [ ] CI/CD
